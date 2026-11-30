package com.ruoyi.expert.service;

import java.time.*;
import java.sql.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.*;
import com.ruoyi.expert.domain.ServiceWorkflow.*;
import com.ruoyi.expert.domain.ServiceCoordination.Evidence;
import com.ruoyi.expert.mapper.ServiceTaskMapper;

@Service
public class WorkflowIssueService {
    private final WorkflowStore store;
    private final ServiceTaskService tasks;
    private final ServiceTaskMapper mapper;
    private final ServiceOperator operator;
    private final ServiceCoordinationService coordination;

    public WorkflowIssueService(WorkflowStore store, ServiceTaskService tasks, ServiceTaskMapper mapper,
            ServiceOperator operator, ServiceCoordinationService coordination) {
        this.store = store;
        this.tasks = tasks;
        this.mapper = mapper;
        this.operator = operator;
        this.coordination = coordination;
    }

    static void require(boolean valid, String message) {
        if (!valid)
            throw new ServiceException(message);
    }

    static void required(String value, String name) {
        require(value != null && !value.isBlank() && value.length() <= 1000, name + "不能为空或超过1000字");
    }

    static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }

    private ServiceTask lock(String order) {
        mapper.lockOrder(order);
        var task = tasks.authorizedTask(order);
        require(!Set.of("ARCHIVED", "TERMINATED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus()),
                "工单已经结束");
        return task;
    }

    public boolean canApply(ServiceTask task) {
        return tasks.hasDuty(task, "LEAD_EXPERT", "COLLABORATOR") && !tasks.awaitingHandoff(task, operator.userId())
                && Set.of("WAIT_CONFIRM", "IN_PROGRESS").contains(task.getExecutionStatus())
                && !store.exists(
                        "select count(*) from expert_service_issue i join expert_service_member m on m.member_id=i.member_id where i.order_id=? and m.user_id=? and m.member_status='ACTIVE' and i.kind in ('DELAY','WITHDRAWAL') and i.issue_status in ('PENDING','CONTACTED','PAUSED','REPLACING','RESUME_PENDING','AWAITING_ADJUSTMENT')",
                        task.getOrderId(), operator.userId())
                && task.getNodes().stream()
                        .anyMatch(n -> Objects.equals(n.getResponsibleUserId(), operator.userId())
                                && !"COMPLETED".equals(n.getNodeStatus()));
    }

    public List<Issue> issues(ServiceTask task) {
        boolean manage = tasks.hasDuty(task, "BUSINESS");
        if (!manage && !tasks.hasDuty(task, "LEAD_EXPERT", "COLLABORATOR"))
            return List.of();
        var args = manage ? new Object[] { task.getOrderId() }
                : new Object[] { task.getOrderId(), operator.userId() };
        return store.db.query(
                "select i.*, c.case_status,(select r.request_id from expert_service_change_request r where r.issue_id=i.issue_id and r.state='PENDING') arrangement_request from expert_service_issue i left join expert_service_coordination c on c.case_id=i.case_id and c.order_id=i.order_id where i.order_id=?"
                        + (manage ? "" : " and applicant_id=?") + " order by i.created_time desc,i.issue_id",
                (rs, k) -> {
                    String id = rs.getString("issue_id"), status = rs.getString("issue_status");
                    var events = store.db.query(
                            "select * from expert_service_issue_event where issue_id=? order by event_id",
                            (r, i) -> new Event(r.getString("event_type"), r.getString("note"),
                                    r.getString("operator_name"), time(r, "event_time"), r.getString("channel"),
                                    time(r, "reply_deadline"), r.getLong("event_id")),
                            id);
                    var nodes = store.db.queryForList(
                            "select node_code from expert_service_issue_node where issue_id=? order by node_code",
                            String.class, id);
                    var actions = new ArrayList<String>();
                    boolean live = Set.of("PENDING", "CONTACTED", "PAUSED", "AWAITING_ADJUSTMENT").contains(status)
                            && !Set.of("ARCHIVED", "TERMINATED", "TERMINATED_ARCHIVED")
                                    .contains(task.getExecutionStatus());
                    if (live) {
                        if (rs.getLong("applicant_id") == operator.userId()) {
                            actions.add("REPLY");
                            if (!rs.getBoolean("decided")
                                    && Set.of("DELAY", "WITHDRAWAL").contains(rs.getString("kind")))
                                actions.add("WITHDRAW");
                        }
                        if (manage) {
                            actions.add("CONTACT");
                            if (!"WITHDRAWAL".equals(rs.getString("kind"))
                                    || events.stream().anyMatch(e -> "CONTACTED".equals(e.eventType()))) {
                                actions.addAll(List.of("REPLACE", "TERMINATE"));
                                if ("PAUSED".equals(status))
                                    actions.add("RESUME");
                                else
                                    actions.addAll(List.of("CONTINUE", "PAUSE"));
                            }
                        }
                    }
                    if ("REPLACING".equals(status) && rs.getLong("applicant_id") == operator.userId())
                        actions.add("REPLY");
                    if (manage && "RESUME_PENDING".equals(status))
                        actions.add("TERMINATE");
                    if (manage && "REPLACING".equals(status)
                            && Set.of("VERIFIED", "REQUESTED", "INVITED", "PROPOSED", "STALE")
                                    .contains(Objects.toString(rs.getString("case_status"), "")))
                        actions.add("TERMINATE");
                    if ("TERMINATED".equals(task.getExecutionStatus()) && "TERMINATED".equals(status)
                            && (manage || rs.getLong("applicant_id") == operator.userId()))
                        actions.add("HANDOVER");
                    return new Issue(id, rs.getString("kind"), rs.getString("node_code"),
                            rs.getLong("applicant_id"), rs.getString("applicant_name"),
                            status, rs.getString("reason"), time(rs, "requested_end"),
                            rs.getString("completed_work"), rs.getString("remaining_work"),
                            rs.getString("case_id"), time(rs, "created_time"), events, actions, nodes,
                            manage ? store.db
                                    .queryForList(
                                            "select phonenumber from sys_user where user_id=? and del_flag='0'",
                                            String.class, rs.getLong("applicant_id"))
                                    .stream().filter(Objects::nonNull).findFirst().orElse(null) : null,
                            rs.getString("case_status"), manage ? rs.getString("arrangement_request") : null);
                }, args);
    }

    private Issue permitted(ServiceTask task, String id, String action) {
        return issues(task).stream().filter(i -> i.issueId().equals(id) && i.allowedActions().contains(action))
                .findFirst()
                .orElseThrow(() -> new ServiceException("当前用户或异常状态不允许此操作", 403));
    }

    @Transactional
    public String apply(String order, Application in) {
        var task = lock(order);
        require(in != null && in.kind() != null && Set.of("DELAY", "WITHDRAWAL").contains(in.kind()), "请选择申请类型");
        require(in.requestId() != null && !in.requestId().isBlank() && in.requestId().length() <= 100, "请提供有效申请编号");
        required(in.reason(), "申请原因");
        var prior = store.db.queryForList(
                "select issue_id from expert_service_issue where order_id=? and applicant_id=? and request_id=?",
                String.class, order, operator.userId(), in.requestId());
        if (!prior.isEmpty()) {
            var old = issues(task).stream().filter(i -> i.issueId().equals(prior.getFirst())).findFirst()
                    .orElseThrow();
            require(old.kind().equals(in.kind()) && old.reason().equals(in.reason())
                    && Objects.equals(old.requestedEnd(), in.requestedEnd())
                    && Objects.equals(old.remainingWork(), in.remainingWork())
                    && Objects.equals(old.completedWork(), in.completedWork())
                    && ("WITHDRAWAL".equals(in.kind()) || Objects.equals(old.nodeCode(), in.nodeCode())),
                    "相同申请编号的内容不一致");
            return old.issueId();
        }
        require(canApply(task), "请核对本人未完成节点及已有延期或退出申请");
        boolean withdrawal = "WITHDRAWAL".equals(in.kind());
        var nodes = task.getNodes().stream()
                .filter(n -> operator.userId().equals(n.getResponsibleUserId())
                        && !"COMPLETED".equals(n.getNodeStatus())
                        && (withdrawal || n.getNodeCode().equals(in.nodeCode())))
                .toList();
        require(!nodes.isEmpty(), "请选择本人未完成的节点");
        if (withdrawal) {
            required(in.completedWork(), "已完成事项");
            required(in.remainingWork(), "剩余事项及交接说明");
        } else
            require(in.requestedEnd() != null && in.requestedEnd().isAfter(store.now())
                    && in.requestedEnd().isAfter(nodes.getFirst().getPlannedEnd()), "预计完成时间须晚于当前时间及原期限");
        long member = task
                .getMembers().stream().filter(m -> operator.userId().equals(m.getUserId())
                        && "ACTIVE".equals(m.getMemberStatus()) && m.getExpertId() != null)
                .findFirst().orElseThrow().getMemberId();
        String id = UUID.randomUUID().toString();
        store.db.update(
                "insert into expert_service_issue(issue_id,order_id,member_id,applicant_id,applicant_name,kind,node_code,issue_status,reason,requested_end,completed_work,remaining_work,request_id,created_time) values(?,?,?,?,?,?,?,'PENDING',?,?,?,?,?,?)",
                id, order, member, operator.userId(), operator.username(), in.kind(),
                nodes.getFirst().getNodeCode(), in.reason(), in.requestedEnd(), in.completedWork(),
                in.remainingWork(), in.requestId(), store.now());
        nodes.forEach(
                n -> store.db.update("insert into expert_service_issue_node values(?,?)", id, n.getNodeCode()));
        for (var n : nodes) {
            var alerts = store.db.queryForList(
                    "select issue_id from expert_service_issue where order_id=? and member_id=? and node_code=? and kind in ('OVERDUE','STALLED','LATE_START','UNRESPONSIVE') and issue_status in ('PENDING','CONTACTED')",
                    String.class, order, member, n.getNodeCode());
            for (String alert : alerts) {
                event(id, "LINKED_ALERT", "关联提醒 " + alert, null, null, store.now());
                event(alert, "MERGED", "合并至主动申请 " + id, null, null, store.now());
                status(alert, "RESOLVED");
                store.finishIssue(alert);
            }
        }
        event(id, "APPLIED", in.reason(), null, null, store.now());
        store.notifyBusiness(order, id, "专家提交异常申请", in.reason());
        return id;
    }

    private void event(String id, String type, String note, String channel, LocalDateTime deadline,
            LocalDateTime at) {
        store.db.update(
                "insert into expert_service_issue_event(issue_id,event_type,note,operator_name,event_time,channel,reply_deadline) values(?,?,?,?,?,?,?)",
                id, type, note, operator.username(), at, channel, deadline);
    }

    @Transactional
    public void handover(String order, String id, String note) {
        mapper.lockOrder(order);
        permitted(tasks.authorizedTask(order), id, "HANDOVER");
        required(note, "交接补充说明");
        event(id, "HANDOVER", note, null, null, store.now());
        mapper.insertTimeline(order, "COORDINATION", "TERMINATION_HANDOVER", note, operator.userId(),
                operator.username());
    }

    @Transactional
    public void reply(String order, String id, String note) {
        permitted(lock(order), id, "REPLY");
        required(note, "回复");
        event(id, "REPLIED", note, null, null, store.now());
        store.finishIssue(id);
        store.notifyBusiness(order, id, "专家已回复", note);
    }

    @Transactional
    public void withdraw(String order, String id) {
        permitted(lock(order), id, "WITHDRAW");
        status(id, "WITHDRAWN");
        event(id, "WITHDRAWN", "申请人已撤回", null, null, store.now());
        store.finishIssue(id);
    }

    @Transactional
    public void contact(String order, String id, Contact in) {
        var issue = permitted(lock(order), id, "CONTACT");
        require(in != null && in.channel() != null && !in.channel().isBlank() && in.channel().length() <= 80,
                "请选择联系方式");
        required(in.result(), "联系结果");
        LocalDateTime at = in.contactedAt() == null ? store.now() : in.contactedAt();
        require(!at.isAfter(store.now().plusMinutes(1)), "联系时间不能晚于当前时间");
        LocalDateTime due = null;
        String note = in.result();
        if (in.requiresReply()) {
            required(in.awaitedItem(), "待回复事项");
            due = in.replyDeadline();
            require(due != null && due.isAfter(at), "请填写晚于联系时间的回复期限");
            note += "；待回复：" + in.awaitedItem();

        }
        event(id, "CONTACTED", note, in.channel(), due, at);
        if ("PENDING".equals(issue.status()))
            status(id, "CONTACTED");
        store.finishIssue(id);
        if (in.requiresReply())
            store.notify(order, id, issue.applicantId(), "请回复经办联系", in.awaitedItem(), "coordination");
    }

    private void status(String id, String status) {
        store.db.update("update expert_service_issue set issue_status=? where issue_id=?", status, id);
    }

    private void reserveAdjustment(ServiceTask task, String id, String code, LocalDateTime end) {
        String order = task.getOrderId();
        require(!store.exists(
                "select count(*) from expert_service_change_request where order_id=? and state='PENDING'", order) &&
                !store.exists(
                        "select count(*) from expert_service_coordination where order_id=? and case_status='CONFIRMING'",
                        order),
                "已有正式安排请求待回执");
        store.db.update("insert into expert_service_change_request values(?,?,?,?,?,?,?,?,'PENDING')",
                UUID.randomUUID().toString(), id, order, task.getOrganizationId(), task.getTaskId(),
                task.getDivisionVersion(), code, end);
    }

    @Transactional
    public String changeDeadline(String order, String code, NodeDeadline in) {
        var task = lock(order);
        require(ServiceNodePlan.planner(task,operator.userId()), "仅本单唯一专家或牵头专家可修改节点期限");
        tasks.requireServingExpert(task);
        require(in != null && in.plannedEnd() != null && in.plannedEnd().isAfter(store.now()), "请填写未来期限");
        required(in.note(), "变更理由");
        store.guardNode(order, code, true);
        var node = task.getNodes().stream()
                .filter(n -> code.equals(n.getNodeCode()) && !"COMPLETED".equals(n.getNodeStatus())).findFirst()
                .orElseThrow(() -> new ServiceException("请选择未完成的节点"));
        var owner = task
                .getMembers().stream().filter(m -> Objects.equals(m.getUserId(), node.getResponsibleUserId())
                        && m.getExpertId() != null && "ACTIVE".equals(m.getMemberStatus()))
                .findFirst().orElseThrow();
        require(!store.exists(
                "select count(*) from expert_service_change_request where order_id=? and state='PENDING'", order),
                "已有正式变更待回执");
        String id = UUID.randomUUID().toString();
        boolean formal = in.formalChange() || in.plannedEnd().isAfter(task.getPlannedEnd())
                || in.plannedEnd().isBefore(task.getPlannedStart());
        store.db.update(
                "insert into expert_service_issue(issue_id,order_id,member_id,applicant_id,applicant_name,kind,node_code,issue_status,reason,requested_end,decided,created_time) values(?,?,?,?,?,'SCOPE_CHANGE',?,?,?,?,1,?)",
                id, order, owner.getMemberId(), owner.getUserId(), "责任专家 " + owner.getUserId(), code,
                formal ? "AWAITING_ADJUSTMENT" : "RESOLVED", in.note(), in.plannedEnd(), store.now());
        store.db.update("insert into expert_service_issue_node values(?,?)", id, code);
        if (formal)
            reserveAdjustment(task,id,code,in.plannedEnd());
        else
            store.db.update(
                    "update expert_service_node set planned_end=?,version=version+1 where order_id=? and node_code=?",
                    in.plannedEnd(), order, code);
        String trace = "原期限 " + node.getPlannedEnd() + "，申请期限 " + in.plannedEnd() + "，依据 " + in.note();
        event(id, formal ? "ADJUST" : "DEADLINE_CHANGED", trace, null, null, store.now());
        mapper.insertTimeline(order, "EXECUTION", formal ? "ADJUST_REQUESTED" : "DEADLINE_CHANGED", trace,
                operator.userId(), operator.username());
        return id;
    }

    public void dispatchReplacement(String order, String issueId) {
        var issue = issues(tasks.authorizedTask(order)).stream().filter(i -> i.issueId().equals(issueId))
                .findFirst().orElseThrow();
        coordination.requestReplacement(order, issue.caseId());
    }

    @Transactional
    public void decide(String order, String id, Decision in) {
        var task = lock(order);
        require(in != null && in.action() != null, "请选择决定");
        var issue = permitted(task, id, in.action());
        require(tasks.hasDuty(task, "BUSINESS"), "仅本单经办可决定");
        required(in.note(), "决定依据");
        if (store.exists(
                "select count(*) from expert_service_coordination where order_id=? and original_user_id=? and case_status='CONFIRMING'",
                order, issue.applicantId()))
            throw new ServiceException("相关节点正等待接续确认回执");
        require(issue.nodeCodes().stream()
                .anyMatch(code -> task.getNodes().stream()
                        .anyMatch(n -> code.equals(n.getNodeCode()) && !"COMPLETED".equals(n.getNodeStatus())
                                && n.getResponsibleUserId() == issue.applicantId()))
                || "CONTINUE".equals(in.action()), "事项已完成或负责人已变更");
        require((in.completedWork() == null || in.completedWork().length() <= 1000)
                && (in.remainingWork() == null || in.remainingWork().length() <= 1000)
                && (in.materialDisposition() == null || in.materialDisposition().length() <= 1000),
                "工作与材料说明每项最多1000字");
        String state = switch (in.action()) {
        case "CONTINUE" -> "RESOLVED";
        case "RESUME" -> {
            var node = task.getNodes().stream().filter(n -> n.getNodeCode().equals(issue.nodeCode())).findFirst()
                    .orElseThrow();
            require(node.getPlannedEnd().isAfter(store.now()), "原期限已过，请先由唯一专家或牵头专家调整");
            require(in.plannedEnd()==null || in.plannedEnd().equals(node.getPlannedEnd()), "节点期限由唯一专家或牵头专家调整");
            event(id, "RESUMED", "已按原期限恢复", null, null, store.now());
            yield "RESOLVED";
        }
        case "PAUSE" -> "PAUSED";
        case "ADJUST" -> {
            throw new ServiceException("节点期限由唯一专家或牵头专家核对后调整");
        }
        case "REPLACE" -> {
            required(in.completedWork(), "已完成工作");
            required(in.remainingWork(), "剩余工作");
            required(in.materialDisposition(), "交接说明");
            var c = coordination.verify(order,
                    new Evidence(issue.nodeCode(), issue.kind().equals("DELAY") ? "SCOPE_CHANGE" : issue.kind(),
                            issue.events().stream().filter(e -> "CONTACTED".equals(e.eventType())).map(Event::note)
                                    .reduce((a, b) -> b).orElse(in.note()),
                            in.note(), in.completedWork(), in.remainingWork()));
            store.db.update("update expert_service_issue set case_id=? where issue_id=?", c.caseId(), id);
            for (var node : task.getNodes())
                if (Objects.equals(node.getResponsibleUserId(), issue.applicantId())
                        && !"COMPLETED".equals(node.getNodeStatus())
                        && !issue.nodeCodes().contains(node.getNodeCode()))
                    store.db.update("insert into expert_service_issue_node values(?,?)", id, node.getNodeCode());
            coordination.prepareReplacement(order, c.caseId());
            yield "REPLACING";
        }
        case "TERMINATE" -> {
            require(!store.exists(
                    "select count(*) from expert_service_coordination where order_id=? and case_status='CONFIRMING'",
                    order), "接续确认结果未知，须先查询回执");
            required(in.completedWork(), "已完成工作");
            required(in.remainingWork(), "剩余事项");
            required(in.materialDisposition(), "材料处置");
            store.db.update("update expert_service_order set termination_issue=?,termination_note=?,material_disposition=?,terminated_by=?,terminated_at=? where order_id=?",
                    id, in.note(), in.materialDisposition(), operator.username(), store.now(), order);
            mapper.updateExecutionStatus(order, "TERMINATED");
            store.db.update(
                    "update expert_service_budget set status='CANCELLED' where order_id=? and status='PENDING'",
                    order);
            store.db.update(
                    "update expert_service_coordination set case_status='CANCELLED' where order_id=? and case_status='VERIFIED'",
                    order);
            store.db.update(
                    "update expert_service_coordination set case_status='CANCEL_PENDING',delivery_note='等待安排服务确认取消' where order_id=? and case_status in ('REQUESTED','INVITED','PROPOSED','STALE')",
                    order);
            store.db.update(
                    "update expert_service_issue set issue_status='TERMINATED',decided=1 where order_id=? and issue_status in ('PENDING','CONTACTED','PAUSED','REPLACING','RESUME_PENDING','AWAITING_ADJUSTMENT')",
                    order);
            store.db.update("""
                    update expert_service_notice set state='CLOSED',closed_time=?,closed_reason='工单终止'
                    where subject_type='ORDER' and subject_id=? and notice_kind='ACTION' and state='OPEN'
                    """, store.now(), order);
            for (var user : task.getMembers().stream().filter(m -> m.getExpertId() != null)
                    .map(ServiceTaskMember::getUserId).distinct().toList())
                store.notify(order, null, user, "工单终止，请核对任职结算", "请核对本人实际工作并申报费用或零额说明", "finance");
            yield "TERMINATED";
        }
        default -> throw new ServiceException("无效的处置决定");
        };
        if (!Set.of("ADJUST", "RESUME").contains(in.action()))
            store.db.update(
                    "update expert_service_change_request set state='SUPERSEDED' where issue_id=? and state='PENDING'",
                    id);
        if ("TERMINATE".equals(in.action()))
            store.db.update(
                    "update expert_service_change_request set state='SUPERSEDED' where order_id=? and state='PENDING'",
                    order);
        store.db.update("update expert_service_issue set issue_status=?,decided=1 where issue_id=?", state, id);
        var explanation = new StringBuilder(in.note());
        if (in.plannedEnd() != null && Set.of("ADJUST", "RESUME").contains(in.action()))
            explanation.append("；建议截止 ").append(in.plannedEnd());
        event(id, in.action(), explanation.toString(), null, null, store.now());
        if (in.completedWork() != null && !in.completedWork().isBlank())
            event(id, "WORK_COMPLETED", in.completedWork(), null, null, store.now());
        if (in.remainingWork() != null && !in.remainingWork().isBlank())
            event(id, "WORK_REMAINING", in.remainingWork(), null, null, store.now());
        if (in.materialDisposition() != null && !in.materialDisposition().isBlank())
            event(id, "MATERIAL_DISPOSITION", in.materialDisposition(), null, null, store.now());
        store.finishIssue(id);
        store.notify(order, id, issue.applicantId(), "异常办理决定", in.note(), "coordination");
        mapper.insertTimeline(order, "COORDINATION", "ISSUE_" + in.action(), in.note(), operator.userId(),
                operator.username());
    }
}
