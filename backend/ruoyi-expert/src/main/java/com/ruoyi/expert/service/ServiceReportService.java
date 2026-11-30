package com.ruoyi.expert.service;

import java.time.LocalDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceCoordination.ReportEvent;
import com.ruoyi.expert.domain.ServiceDocument;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.mapper.ServiceDocumentMapper;
import com.ruoyi.expert.mapper.ServiceTaskMapper;

@Service
public class ServiceReportService {
    @org.springframework.beans.factory.annotation.Autowired
    private WorkflowStore workflowStore;
    private final ServiceTaskService tasks;
    private final ServiceTaskMapper orders;
    private final ServiceDocumentMapper files;
    private final ServiceOperator operator;
    private final JdbcTemplate db;
    private final String defaultAuthority;
    private static final Set<String> CLOSED = Set.of("ARCHIVED", "TERMINATED", "TERMINATED_ARCHIVED");
    private static final Set<String> EXPERT = Set.of("LEAD_EXPERT", "COLLABORATOR");

    public ServiceReportService(ServiceTaskService tasks, ServiceTaskMapper orders, ServiceDocumentMapper files,
            ServiceOperator operator, JdbcTemplate db,
            @Value("${expert.service.report-authority:LOCAL}") String authority) {
        this.tasks = tasks;
        this.orders = orders;
        this.files = files;
        this.operator = operator;
        this.db = db;
        defaultAuthority = authority.toUpperCase(Locale.ROOT);
        if (!Set.of("LOCAL", "EXTERNAL").contains(defaultAuthority))
            throw new IllegalArgumentException("report-authority must be LOCAL or EXTERNAL");
    }

    public record Submit(String fileId, List<String> partFileIds) {
    }

    public record Review(String versionKey, String status, String reason, Long targetMemberId) {
    }

    public record Pending(String key, String title, String description, Long userId, String role, String recordId) {
    }

    public record Part(String fileId, Long memberId, Long userId, String expertId, String fileName,
            String fileVersion, LocalDateTime uploadedAt) {
    }

    public record Fact(String eventId, String reportId, String versionKey, String version, String status,
            String source,
            String channel, LocalDateTime occurredAt, String fileId, String artifactRef, String reason,
            Long authorMemberId,
            Long targetMemberId, List<String> contributors, List<String> partFileIds) {
    }

    public record History(String authority, List<Fact> facts, List<Part> parts, List<Pending> actions,
            boolean correctionRequested) {
    }

    private String authority(String order) {
        if (exists("select count(*) from expert_service_report_part where order_id=?", order))
            return "LOCAL";
        var channels = db.queryForList(
                "select event_source from expert_service_report_event where order_id=? and event_source in ('INTERFACE','LOCAL') order by sequence_id limit 1",
                String.class, order);
        return channels.isEmpty() ? defaultAuthority : "LOCAL".equals(channels.getFirst()) ? "LOCAL" : "EXTERNAL";
    }

    private boolean correction(String order) {
        var rows = db.queryForList(
                "select decision from expert_service_result_decision where order_id=? order by decision_id desc limit 1",
                String.class, order);
        return !rows.isEmpty() && "CORRECTION_REQUESTED".equals(rows.getFirst());
    }

    private boolean exists(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args) > 0;
    }

    boolean linkedPart(String order, String fileId) {
        return exists(
                "select count(*) from expert_service_report_part_link l join expert_service_report_version v on v.version_key=l.version_key where v.order_id=? and l.file_id=?",
                order, fileId)
                || exists(
                        """
                    select count(*) from expert_service_document d where d.order_id=? and d.file_id=? and d.purpose='REPORT_PART'
                    and not exists(select 1 from expert_service_report_part p where p.file_id=d.file_id)
                    and exists(select 1 from expert_service_report_event e where e.order_id=d.order_id
                    and not exists(select 1 from expert_service_report_version v where v.order_id=e.order_id and v.version_key=e.report_version))
                    """,
                        order, fileId);
    }

    boolean submittedFile(String order, String fileId) {
        return exists("select count(*) from expert_service_report_event where order_id=? and report_version=?",
                order, fileId);
    }

    private static boolean active(ServiceTaskMember m) {
        return "ACTIVE".equals(m.getMemberStatus());
    }

    private static boolean expert(ServiceTaskMember m) {
        return active(m) && EXPERT.contains(m.getResponsibility()) && m.getExpertId() != null;
    }

    private List<ServiceTaskMember> experts(ServiceTask task) {
        return task.getMembers().stream().filter(ServiceReportService::expert)
                .sorted(Comparator.comparing(m -> !"LEAD_EXPERT".equals(m.getResponsibility()))).toList();
    }

    private List<ServiceTaskMember> missingParts(ServiceTask task, List<Part> parts) {
        var authors = parts.stream().map(Part::memberId).collect(java.util.stream.Collectors.toSet());
        return experts(task).stream().filter(m -> !authors.contains(m.getMemberId())).toList();
    }

    private void requireTeamParts(ServiceTask task, List<Part> parts, String message) {
        var missing = missingParts(task, parts);
        if (!missing.isEmpty())
            throw new ServiceException(message + missing.stream()
                    .map(m -> Objects.toString(m.getDisplayName(), m.getExpertId()))
                    .collect(java.util.stream.Collectors.joining("、")));
    }

    private boolean executionComplete(ServiceTask task) {
        return "COMPLETED".equals(task.getExecutionStatus()) && task.getNodes().stream()
                .allMatch(n -> "COMPLETED".equals(n.getNodeStatus()) || "CANCELLED".equals(n.getNodeStatus()));
    }

    private boolean team(ServiceTask task) {
        return experts(task).stream().map(ServiceTaskMember::getUserId).distinct().count() > 1;
    }

    private ServiceTaskMember ownExpert(ServiceTask task) {
        return experts(task).stream()
                .filter(m -> m.getUserId().equals(operator.userId()) && m.getConfirmedTime() != null)
                .findFirst().orElseThrow(() -> new ServiceException("请由已确认任务的专家本人办理", 403));
    }

    private boolean canAuthor(ServiceTask t) {
        return !CLOSED.contains(t.getExecutionStatus())
                && ("NOT_SUBMITTED".equals(t.getReportStatus()) || "RETURNED".equals(t.getReportStatus())
                        || "APPROVED".equals(t.getReportStatus()) && correction(t.getOrderId()));
    }

    void checkUpload(ServiceTask task, String purpose) {
        requireAuthor(task, purpose);
        if ("REPORT_FINAL".equals(purpose) && team(task))
            requireTeamParts(task, parts(task.getOrderId()), "以下专家尚未提交分项报告：");
    }

    private ServiceTaskMember requireAuthor(ServiceTask task, String purpose) {
        var member = ownExpert(task);
        tasks.requireServingExpert(task);
        require("LOCAL".equals(authority(task.getOrderId())), "本工单由外部报告系统办理");
        require(canAuthor(task), "当前报告版本已锁定");
        if ("REPORT_PART".equals(purpose) && !team(task)) {
            var revision = componentRevision(task, latest(task.getOrderId()), parts(task.getOrderId()));
            require(revision != null && member.getUserId().equals(revision.userId()), "单人任务请提交服务报告");
        } else if ("REPORT_FINAL".equals(purpose))
            require("LEAD_EXPERT".equals(member.getResponsibility()) || !team(task), "请由责任专家提交汇总报告");
        return member;
    }

    void recordPart(ServiceTask task, ServiceDocument file) {
        var revision = componentRevision(task, latest(task.getOrderId()), parts(task.getOrderId()));
        Long author = revision != null && operator.userId().equals(revision.userId()) ? revision.memberId()
                : ownExpert(task).getMemberId();
        db.update("""
                insert into expert_service_report_version
                  (version_key,order_id,report_id,version_label,version_kind,authority,file_id,author_member_id)
                values(?,?,?,?,'PART','LOCAL',?,?)
                """, file.fileId(), task.getOrderId(), file.fileId(), file.fileVersion(), file.fileId(), author);
    }

    private List<Part> parts(String order) {
        return db.query("""
            select p.file_id,p.member_id,m.user_id,m.expert_id,d.file_name,d.file_version,d.uploaded_time
            from expert_service_report_part p join expert_service_member m on p.member_id=m.member_id
            join expert_service_document d on d.file_id=p.file_id and d.order_id=p.order_id
            where p.order_id=? order by p.part_seq desc
            """, (r, i) -> new Part(r.getString(1), r.getLong(2), r.getLong(3), r.getString(4), r.getString(5),
                r.getString(6), r.getObject(7, LocalDateTime.class)), order);
    }

    private List<Fact> facts(String order, boolean latestOnly) {
        String sql = """
            select e.event_id,e.report_id,e.report_version,coalesce(v.version_label,d.file_version,e.report_version),
            e.report_status,e.source_name,e.event_source,case when e.source_name is not null then e.occurred_at end,
            d.file_id,v.artifact_ref,case when e.source_name is not null then e.reason end,
            v.author_member_id,t.target_member_id from expert_service_report_event e
            left join expert_service_report_version v on v.version_key=e.report_version and v.order_id=e.order_id
            left join expert_service_document d on d.file_id=coalesce(v.file_id,e.report_version) and d.order_id=e.order_id and d.purpose='REPORT_FINAL'
            left join expert_service_report_return t on t.event_id=e.event_id
            where e.order_id=? order by e.sequence_id desc
            """;
        return db.query(sql + (latestOnly ? " limit 1" : ""), (r, i) -> {
            String key = r.getString(3);
            var contributors = db.queryForList(
                    "select expert_id from expert_service_report_contributor where file_id=? order by expert_id",
                    String.class, key);
            var links = db.queryForList(
                    "select file_id from expert_service_report_part_link where version_key=? order by file_id",
                    String.class, key);
            return new Fact(r.getString(1), r.getString(2), key, r.getString(4), r.getString(5),
                    Objects.requireNonNullElse(r.getString(6), "历史来源待核对"),
                    r.getString(7), r.getObject(8, LocalDateTime.class), r.getString(9), r.getString(10),
                    r.getString(11), r.getObject(12, Long.class), r.getObject(13, Long.class), contributors, links);
        }, order);
    }

    private Fact latest(String order) {
        var rows = facts(order, true);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static void require(boolean ok, String message) {
        if (!ok)
            throw new ServiceException(message);
    }

    private static boolean valid(String s, int size) {
        return s != null && !s.isBlank() && s.length() <= size;
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }

    @Transactional(readOnly = true)
    public History history(String order) {
        var task = tasks.requireSection(order, "report");
        if (tasks.customerResultOnly(task)) {
            var current = latest(order);
            if (current == null || !Set.of("APPROVED", "ARCHIVED").contains(current.status()))
                return new History(null, List.of(), List.of(), List.of(), false);
            var formal = new Fact(null, current.reportId(), null, current.version(), "APPROVED", null, null,
                    current.occurredAt(), current.fileId(), current.artifactRef(), null, null, null, List.of(),
                    List.of());
            return new History(null, List.of(formal), List.of(), List.of(), false);
        }
        boolean privileged = tasks.hasDuty(task, "REPORT_REVIEWER", "BUSINESS", "LEAD_EXPERT");
        var allParts = parts(order);
        var rows = facts(order, false);
        var assignedSources = revisionSources(task, rows.isEmpty() ? null : rows.getFirst(), allParts);
        var visibleParts = allParts.stream()
                .filter(p -> tasks.hasDuty(task, "BUSINESS", "LEAD_EXPERT") || p.userId().equals(operator.userId())
                        || assignedSources.contains(p.fileId()) ||
                        tasks.hasDuty(task, "REPORT_REVIEWER") && linkedPart(order, p.fileId()))
                .toList();
        var memberIds = task.getMembers().stream().filter(
                m -> active(m) && operator.userId().equals(m.getUserId()) && EXPERT.contains(m.getResponsibility()))
                .map(ServiceTaskMember::getMemberId).toList();
        var shown = new ArrayList<Fact>();
        for (var f : rows) {
            var revision = privileged ? null : componentRevision(task, f, allParts);
            if (privileged || revision != null && operator.userId().equals(revision.userId())
                    || f.authorMemberId() != null && memberIds.contains(f.authorMemberId())
                    || f.targetMemberId() != null && memberIds.contains(f.targetMemberId()))
                shown.add(f);
            else if (tasks.hasDuty(task, "CUSTOMER") && tasks.reportReady(task) && !rows.isEmpty()
                    && rows.getFirst().versionKey().equals(f.versionKey())
                    && Set.of("APPROVED", "ARCHIVED").contains(f.status())) {
                shown.add(new Fact(f.eventId(), f.reportId(), f.versionKey(), f.version(), f.status(), f.source(),
                        f.channel(), f.occurredAt(), f.fileId(), f.artifactRef(), null, null, null, List.of(),
                        List.of()));
                break;
            }
        }
        return new History(authority(order), shown, visibleParts,
                pending(task).stream().filter(p -> p.userId().equals(operator.userId())).toList(),
                correction(order));
    }

    Set<String> revisionSources(ServiceTask task) {
        if (!"RETURNED".equals(task.getReportStatus()) || !tasks.hasDuty(task, "LEAD_EXPERT", "COLLABORATOR"))
            return Set.of();
        return revisionSources(task, latest(task.getOrderId()), parts(task.getOrderId()));
    }

    private Set<String> revisionSources(ServiceTask task, Fact current, List<Part> parts) {
        var revision = componentRevision(task, current, parts);
        if (revision == null || !operator.userId().equals(revision.userId()))
            return Set.of();
        var sources = new HashSet<String>();
        for (var p : parts)
            if (p.memberId().equals(current.targetMemberId()) && current.partFileIds().contains(p.fileId()))
                sources.add(p.fileId());
        return sources;
    }

    private boolean eligibleReviewer(ServiceTask task, Fact f, Long user) {
        return f != null && task.getMembers().stream().noneMatch(m -> m.getUserId().equals(user) &&
                (Objects.equals(m.getMemberId(), f.authorMemberId())
                        || m.getExpertId() != null && f.contributors().contains(m.getExpertId())));
    }

    private record Revision(Long memberId, Long userId, String revisedFileId) {
    }

    /** Keep the original return immutable and follow confirmed appointment transfers for outstanding revisions. */
    private Revision componentRevision(ServiceTask task, Fact current, List<Part> parts) {
        if (current == null || !"RETURNED".equals(current.status()) || current.targetMemberId() == null ||
                current.targetMemberId().equals(current.authorMemberId())
                || parts.stream().noneMatch(p -> p.memberId().equals(current.targetMemberId())
                        && current.partFileIds().contains(p.fileId())))
            return null;
        Long target = current.targetMemberId();
        var visited = new HashSet<Long>();
        while (visited.add(target)) {
            Long id = target;
            var owner = task.getMembers().stream().filter(m -> id.equals(m.getMemberId())).findFirst()
                    .orElseThrow();
            var revised = db.queryForList(
                    """
                select p.file_id from expert_service_report_part p join expert_service_report_return t on t.event_id=?
                where p.order_id=? and p.member_id=? and p.part_seq>t.part_seq_at_return order by p.part_seq desc limit 1
                """,
                    String.class, current.eventId(), task.getOrderId(), target);
            if (!revised.isEmpty() || active(owner))
                return new Revision(target, owner.getUserId(), revised.isEmpty() ? null : revised.getFirst());
            var successors = db.queryForList(
                    """
                select distinct h.member_id from expert_service_handoff_origin o join expert_service_node_handoff h on h.case_id=o.case_id
                where o.member_id=? and h.order_id=?
                """,
                    Long.class, target, task.getOrderId());
            if (successors.size() != 1)
                return new Revision(target, owner.getUserId(), null);
            target = successors.getFirst();
        }
        throw new ServiceException("请核对该分项报告的交接记录");
    }

    @Transactional(readOnly = true)
    public List<Pending> pending(String order) {
        return pending(tasks.internalTask(order));
    }

    private List<Pending> pending(ServiceTask task) {
        String order = task.getOrderId();
        if (CLOSED.contains(task.getExecutionStatus()) || !"LOCAL".equals(authority(order)))
            return List.of();
        var current = latest(order);
        String round = current == null ? "initial" : current.eventId();
        var out = new ArrayList<Pending>();
        if ("SUBMITTED".equals(task.getReportStatus())) {
            for (var m : task.getMembers())
                if (active(m) && "REPORT_REVIEWER".equals(m.getResponsibility())
                        && eligibleReviewer(task, current, m.getUserId()))
                    out.add(new Pending("review:" + round, "复核服务报告", "查看当前送审版本、引用的分项报告和过程材料。", m.getUserId(),
                            m.getResponsibility(), current.versionKey()));
        } else if (canAuthor(task)) {
            var parts = parts(order);
            var revision = componentRevision(task, current, parts);
            boolean multi = team(task);
            var missing = missingParts(task, parts);
            boolean ready = executionComplete(task) && (!multi || missing.isEmpty());
            boolean replacement = revision != null && revision.revisedFileId() == null;
            var replacing = workflowStore == null ? List.<Long>of()
                    : workflowStore.replacingExperts(order);
            for (var m : experts(task)) {
                if (m.getConfirmedTime() == null || replacing.contains(m.getUserId()))
                    continue;
                boolean lead = !team(task) || "LEAD_EXPERT".equals(m.getResponsibility());
                boolean targeted = replacement && revision.memberId().equals(m.getMemberId());
                if (targeted || multi && missing.contains(m))
                    out.add(new Pending("part:" + round + ":" + m.getMemberId(), "提交分项报告",
                            targeted ? "查看复核意见并提交修订后的分项版本。" : "提交本人承担工作的分项成果。", m.getUserId(),
                            m.getResponsibility(), m.getMemberId().toString()));
                else if (lead && !replacement && ready)
                    out.add(new Pending("submit:" + round, "提交服务报告",
                            current != null && "RETURNED".equals(current.status()) ? "查看修改要求后提交新的报告版本。"
                                    : "选择成果文件及实际采用的分项版本后送审。",
                            m.getUserId(), m.getResponsibility(), m.getMemberId().toString()));
            }
        }
        return out;
    }

    @Transactional
    public void submit(String order, Submit input) {
        orders.lockOrder(order);
        var task = tasks.authorizedTask(order);
        var author = requireAuthor(task, "REPORT_FINAL");
        require(executionComplete(task), "请先完成本单已选执行节点，再正式送审");
        var file = input == null || input.fileId() == null ? null : files.find(input.fileId());
        require(file != null && order.equals(file.orderId()) && "REPORT_FINAL".equals(file.purpose())
                && operator.userId().equals(file.uploadedBy()), "请选择本人在本工单上传的报告文件");
        require(!submittedFile(order, file.fileId()), "已送审文件不可重复使用，请上传新版本");
        var current = latest(order);
        var parts = parts(order);
        var ids = input.partFileIds() == null ? List.<String>of() : input.partFileIds();
        var chosen = parts.stream().filter(p -> ids.contains(p.fileId())).toList();
        require(chosen.size() == ids.size() && chosen.stream().map(Part::userId).distinct().count() == ids.size(),
                "每位分项作者只能引用本工单的一个已提交版本");
        if (team(task))
            requireTeamParts(task, chosen, "请为每位在任专家选定分项版本，尚缺：");
        var revision = componentRevision(task, current, parts);
        if (revision != null)
            require(revision.revisedFileId() != null && ids.contains(revision.revisedFileId()),
                    "须采用分项作者或正式接续专家修订后的最新分项报告");
        String id = current == null ? order : current.reportId();
        String label = Long.toString(1 + db.queryForObject(
                "select count(*) from expert_service_report_event where order_id=? and report_status='SUBMITTED'",
                Long.class, order));
        db.update(
                "insert into expert_service_report_version(version_key,order_id,report_id,version_label,authority,file_id,author_member_id) values(?,?,?,?,?,?,?)",
                file.fileId(), order, id, label, "LOCAL", file.fileId(), author.getMemberId());
        db.update("""
                insert into expert_service_report_contribution
                  (order_id,version_key,contribution_kind,expert_id,member_id) values(?,?,'AUTHOR',?,?)
                """, order, file.fileId(), author.getExpertId(), author.getMemberId());
        for (var part : chosen)
            db.update("""
                    insert into expert_service_report_contribution
                      (order_id,version_key,contribution_kind,expert_id,member_id,part_version_key)
                    values(?,?,'PART',?,?,?)
                    """, order, file.fileId(), part.expertId(), part.memberId(), part.fileId());
        append(task, uuid(), id, file.fileId(), "SUBMITTED", "LOCAL", "专家送审", now(), null, operator.userId(),
                operator.username());
    }

    @Transactional
    public void review(String order, Review input) {
        orders.lockOrder(order);
        var task = tasks.authorizedTask(order);
        if (!tasks.hasDuty(task, "REPORT_REVIEWER"))
            throw new ServiceException("仅本工单指定复核人可以复核", 403);
        require("LOCAL".equals(authority(order)), "本工单由外部报告系统复核");
        var current = latest(order);
        require(!CLOSED.contains(task.getExecutionStatus()) && "SUBMITTED".equals(task.getReportStatus())
                && current != null &&
                input != null && current.versionKey().equals(input.versionKey()), "请刷新并复核当前送审版本");
        if (!eligibleReviewer(task, current, operator.userId()))
            throw new ServiceException("报告作者及贡献者不能复核本人参与的报告", 403);
        require("APPROVED".equals(input.status()) || "RETURNED".equals(input.status()), "复核决定无效");
        require(input.reason() == null || input.reason().length() <= 500, "复核意见最多 500 字");
        String event = uuid();
        Long returnedMember = null;
        if ("RETURNED".equals(input.status())) {
            require(valid(input.reason(), 500), "退回须填写具体修改要求");
            Long target = input.targetMemberId() == null ? current.authorMemberId() : input.targetMemberId();
            var activeAuthors = experts(task);
            boolean actual = Objects.equals(target, current.authorMemberId()) || parts(order).stream().anyMatch(
                    p -> Objects.equals(p.memberId(), target) && current.partFileIds().contains(p.fileId()));
            boolean successor = activeAuthors.stream()
                    .noneMatch(m -> Objects.equals(m.getMemberId(), current.authorMemberId()))
                    && activeAuthors.stream().anyMatch(m -> Objects.equals(m.getMemberId(), target)
                            && "LEAD_EXPERT".equals(m.getResponsibility()));
            require(target != null && (actual || successor)
                    && activeAuthors.stream().anyMatch(m -> m.getMemberId().equals(target)), "请选择本版报告的在任作者或接续责任专家");
            returnedMember = target;
        }
        append(task, event, current.reportId(), current.versionKey(), input.status(), "LOCAL", "报告复核", now(),
                input.reason(), operator.userId(), operator.username());
        if (returnedMember != null)
            db.update("""
                    update expert_service_report_decision set target_member_id=?,
                      part_seq_at_return=(select coalesce(max(part_seq),0) from expert_service_report_part where order_id=?)
                    where event_id=?
                    """, returnedMember, order, event);
    }

    private LocalDateTime now() {
        return workflowStore == null ? LocalDateTime.now() : workflowStore.now();
    }

    private void append(ServiceTask task, String event, String id, String key, String status, String channel,
            String source, LocalDateTime at, String reason, Long actor, String name) {
        String order = task.getOrderId();
        if ("SUBMITTED".equals(status) && "APPROVED".equals(task.getReportStatus())) {
            db.update("""
                    insert into expert_service_report_decision
                      (order_id,event_id,report_version,decision_type,decision,event_source,reason,operator_id,occurred_at)
                    values(?,?,?,'RESULT','CORRECTION_RECEIVED',?,'已提交新的报告版本',?,?)
                    """, order, uuid(), key, channel, actor, at);
        }
        db.update("""
                insert into expert_service_report_decision(order_id,event_id,report_id,report_version,decision_type,
                  decision,event_source,source_name,occurred_at,operator_id,reason)
                values(?,?,?,?,'REPORT',?,?,?,?,?,?)
                """, order, event, id, key, status, channel, source, at, actor, reason);
        db.update(
                "update expert_service_order set report_status=?,version=version+1,update_time=current_timestamp where order_id=?",
                status, order);
        String summary = switch (status) {
        case "SUBMITTED" -> "已提交报告";
        case "APPROVED" -> "报告复核通过";
        case "RETURNED" -> "报告退回修改";
        case "ARCHIVED" -> "正式报告已归档";
        default -> status;
        };
        orders.insertTimeline(order, "REPORT", status, summary, actor, name);
    }

    @Transactional
    public void receive(String order, Long organization, ReportEvent event) {
        if (orders.lockOrder(order) == null || organization == null
                || !organization.equals(orders.selectById(order).getOrganizationId()))
            throw new ServiceException("报告来源机构与工单不符", 403);
        require(event != null && valid(event.eventId(), 100) && valid(event.reportId(), 80)
                && valid(event.reportVersion(), 100)
                && valid(event.source(), 200) && event.occurredAt() != null && !event.occurredAt().isAfter(now())
                && (event.reason() == null || event.reason().length() <= 500), "请核对外部报告标识、版本、来源和事实时间");
        String payload = JSON.toJSONString(event);
        var received = db.queryForList(
                "select payload from expert_service_exchange where source_kind='REPORT' and event_id=? and order_id=?", String.class,
                event.eventId(), order);
        if (!received.isEmpty()) {
            require(payload.equals(received.getFirst()), "相同事件编号的报告事实冲突");
            return;
        }
        require("EXTERNAL".equals(authority(order)), "本工单已配置站内报告写入");
        var task = tasks.internalTask(order);
        require(!CLOSED.contains(task.getExecutionStatus())
                || "ARCHIVED".equals(event.status()) && "ARCHIVED".equals(task.getExecutionStatus()), "工单已关闭");
        require(!exists("select count(*) from expert_service_report_event where event_id=?", event.eventId()),
                "外部事件编号已占用");
        var current = latest(order);
        require(current == null || current.reportId().equals(event.reportId()), "外部报告标识与本工单不符");
        require(current == null || current.occurredAt() == null
                || !event.occurredAt().withNano(0).isBefore(current.occurredAt().withNano(0)), "事实时间早于当前报告事实");
        String key;
        if ("SUBMITTED".equals(event.status())) {
            require("COMPLETED".equals(task.getExecutionStatus()), "请先完成本单已选执行节点，再正式送审");
            require(canAuthor(task) && valid(event.artifactRef(), 500), "提交须携带授权成果引用且使用新版本");
            require(!exists(
                    "select count(*) from expert_service_report_version where order_id=? and report_id=? and version_label=? and authority='EXTERNAL'",
                    order, event.reportId(), event.reportVersion()), "外部版本已存在");
            require(event.contributors() != null && (!event.contributors().isEmpty() || valid(event.reason(), 500)),
                    "请声明实际贡献者或说明不适用原因");
            var people = new LinkedHashSet<>(event.contributors());
            for (String person : people)
                require(valid(person, 100) && task.getMembers().stream()
                        .anyMatch(m -> person.equals(m.getExpertId()) && EXPERT.contains(m.getResponsibility())),
                        "贡献者须属于本工单专家");
            key = uuid();
            db.update(
                    "insert into expert_service_report_version(version_key,order_id,report_id,version_label,authority,artifact_ref) values(?,?,?,?,?,?)",
                    key, order, event.reportId(), event.reportVersion(), "EXTERNAL", event.artifactRef());
            for (String expert : people) {
                var appointments = task.getMembers().stream().filter(m -> expert.equals(m.getExpertId())
                        && EXPERT.contains(m.getResponsibility())).toList();
                Long member = appointments.size() == 1 ? appointments.getFirst().getMemberId() : null;
                db.update("""
                        insert into expert_service_report_contribution(order_id,version_key,contribution_kind,expert_id,member_id)
                        values(?,?,'EXTERNAL',?,?)
                        """, order, key, expert, member);
            }
        } else {
            require(current != null && (event.reportVersion().equals(current.version())
                    || current.artifactRef() == null && event.reportVersion().equals(current.versionKey())),
                    "事件须指向当前外部版本");
            require(event.artifactRef() == null || event.artifactRef().equals(current.artifactRef()),
                    "授权成果引用与送审版本不符");
            require(("APPROVED".equals(event.status()) || "RETURNED".equals(event.status()))
                    && "SUBMITTED".equals(task.getReportStatus())
                    || "ARCHIVED".equals(event.status()) && "APPROVED".equals(task.getReportStatus()), "报告状态转换无效");
            require(!"RETURNED".equals(event.status()) || valid(event.reason(), 500), "退回须提供修改要求");
            key = current.versionKey();
        }
        append(task, event.eventId(), event.reportId(), key, event.status(), "INTERFACE", event.source(),
                event.occurredAt(), event.reason(), 0L, "报告系统");
        db.update("insert into expert_service_exchange(source_kind,event_id,order_id,payload) values('REPORT',?,?,?)",
                event.eventId(), order, payload);
    }
}
