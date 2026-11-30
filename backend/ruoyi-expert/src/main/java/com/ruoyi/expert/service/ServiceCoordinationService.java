package com.ruoyi.expert.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceCoordination.*;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.domain.ServiceTaskNode;
import com.ruoyi.expert.integration.ServiceCollaborationPort;
import com.ruoyi.expert.integration.ServiceReportEventReceiver;
import com.ruoyi.expert.integration.ServiceArrangementEventReceiver;
import com.ruoyi.expert.mapper.ServiceCoordinationMapper;
import com.ruoyi.expert.mapper.ServiceTaskMapper;

@Service
public class ServiceCoordinationService implements ServiceReportEventReceiver, ServiceArrangementEventReceiver {
    private static final Set<String> REASONS = Set.of("LATE_START", "OVERDUE", "STALLED",
            "UNRESPONSIVE", "WITHDRAWAL", "SCOPE_CHANGE");
    private static final Set<String> OPEN = Set.of("VERIFIED", "REQUESTED", "INVITED", "PROPOSED", "CONFIRMING",
            "CANCEL_PENDING", "STALE");
    private static final Set<String> EXPERT = Set.of("LEAD_EXPERT", "COLLABORATOR");
    private final ServiceCoordinationMapper mapper;
    private final ServiceTaskMapper taskMapper;
    @org.springframework.beans.factory.annotation.Autowired
    private WorkflowStore workflowStore;
    @org.springframework.beans.factory.annotation.Autowired
    private ServiceExpertAvailabilityService availability;
    private final ServiceTaskService tasks;
    private final ServiceOperator operator;
    private final ServiceCollaborationPort collaboration;
    private static final Set<String> EXECUTING = Set.of("WAIT_CONFIRM", "IN_PROGRESS");
    @Value("${expert.service.replacement-reply-hours:48}")
    private long replyHours = 48;
    @org.springframework.beans.factory.annotation.Autowired
    ServiceInvitationConsent consent;

    @org.springframework.beans.factory.annotation.Autowired
    public ServiceCoordinationService(ServiceCoordinationMapper mapper, ServiceTaskMapper taskMapper,
            ServiceTaskService tasks, ServiceOperator operator,
            java.util.Optional<ServiceCollaborationPort> external, WorkflowStore store) {
        this(mapper, taskMapper, tasks, operator, external.orElseGet(() -> new LocalServiceArrangement(store)));
    }

    public boolean localArrangement() {
        return collaboration instanceof LocalServiceArrangement;
    }

    public ServiceCoordinationService(ServiceCoordinationMapper mapper, ServiceTaskMapper taskMapper,
            ServiceTaskService tasks, ServiceOperator operator, ServiceCollaborationPort collaboration) {
        this.mapper = mapper;
        this.taskMapper = taskMapper;
        this.tasks = tasks;
        this.operator = operator;
        this.collaboration = collaboration;
    }

    @Transactional(readOnly = true)
    public Overview overview(String orderId) {
        var task = tasks.requireSection(orderId, "coordination");
        boolean business = hasDuty(task, "BUSINESS");
        var now = workflowStore == null ? LocalDateTime.now() : workflowStore.now();
        var reminders = task.getNodes().stream()
                .filter(n -> !"COMPLETED".equals(n.getNodeStatus()))
                .filter(n -> business || Objects.equals(n.getResponsibleUserId(), operator.userId()))
                .map(n -> reminder(task, n, now)).filter(Objects::nonNull).toList();
        if (workflowStore != null)
            reminders = workflowStore.db
                    .query("""
            select i.node_code,n.node_name,i.kind,n.planned_end from expert_service_issue i join expert_service_node n on n.order_id=i.order_id and n.node_code=i.node_code
            where i.order_id=? and (?=1 or i.applicant_id=?) and i.kind in ('LATE_START','OVERDUE','STALLED','UNRESPONSIVE')
            and i.issue_status in ('PENDING','CONTACTED') and n.node_status not in ('COMPLETED','CANCELLED')
            """,
                            (r, k) -> new Reminder(r.getString(1), r.getString(2), r.getString(3),
                                    r.getTimestamp(4).toLocalDateTime()),
                            orderId, business ? 1 : 0, operator.userId());
        var cases = mapper.cases(orderId).stream().filter(c -> business
                || Objects.equals(c.originalUserId(), operator.userId())
                || Objects.equals(c.successorUserId(), operator.userId())).toList();
        return new Overview(reminders, cases,
                (business || hasDuty(task, "REPORT_REVIEWER") || hasDuty(task, "LEAD_EXPERT"))
                        ? mapper.reports(orderId)
                        : List.of());
    }

    private Reminder reminder(ServiceTask task, ServiceTaskNode node, LocalDateTime now) {
        if (node.getPlannedEnd().isBefore(now)) {
            return new Reminder(node.getNodeCode(), node.getNodeName(), "OVERDUE", node.getPlannedEnd());
        }
        boolean awaitingExpert = "PENDING".equals(node.getNodeStatus())
                && task.getMembers().stream()
                        .anyMatch(m -> Objects.equals(m.getUserId(), node.getResponsibleUserId())
                                && "ACTIVE".equals(m.getMemberStatus()) && EXPERT.contains(m.getResponsibility())
                                && m.getConfirmedTime() == null);
        if (awaitingExpert && task.getPlannedStart().isBefore(now)) {
            return new Reminder(node.getNodeCode(), node.getNodeName(), "LATE_START", task.getPlannedStart());
        }
        return null;
    }

    @Transactional
    public CaseRecord verify(String orderId, Evidence e) {
        var task = lockedTask(orderId, "BUSINESS");
        if (e == null || e.reason() == null || !REASONS.contains(e.reason())) {
            throw new ServiceException("请选择异常类型");
        }
        required(e.contact(), 1000, "联系记录");
        required(e.facts(), 1000, "核实事实");
        required(e.completedWork(), 1000, "已完成工作及材料");
        required(e.remainingWork(), 1000, "剩余事项");
        var node = task.getNodes().stream().filter(n -> n.getNodeCode().equals(e.nodeCode())
                && !"COMPLETED".equals(n.getNodeStatus())).findFirst()
                .orElseThrow(() -> new ServiceException("请选择本工单未完成节点"));
        expert(task, node.getResponsibleUserId());
        if (mapper.cases(orderId).stream().anyMatch(c -> OPEN.contains(c.status())
                && Objects.equals(c.nodeCode(), node.getNodeCode()))) {
            throw new ServiceException("该节点已有待处置的核实记录");
        }
        var id = UUID.randomUUID().toString();
        mapper.insertCase(id, orderId, node.getResponsibleUserId(), operator.userId(), e,
                workflowStore == null ? LocalDateTime.now() : workflowStore.now());
        audit(orderId, "EXCEPTION_VERIFIED", "已登记联系和核实结果：" + node.getNodeName());
        return find(orderId, id);
    }

    @Transactional
    public CaseRecord resume(String orderId, String id, Continuation input) {
        var task = lockedTask(orderId, "BUSINESS");
        var c = find(orderId, id);
        if (!Set.of("VERIFIED", "REQUESTED", "INVITED", "PROPOSED", "STALE").contains(c.status())
                || input == null) {
            throw new ServiceException("只有未结异常可登记继续执行决定");
        }
        required(input.decision(), 1000, "经办决定");
        if (workflowStore != null && workflowStore.exists(
                "select count(*) from expert_service_issue where case_id=? and issue_status='REPLACING' and kind='WITHDRAWAL'",
                id)) {
            required(input.continuedServiceFact(), 1000, "撤销退出决定所依据的继续服务事实");
            audit(orderId, "WITHDRAWAL_RESCINDED", input.continuedServiceFact());
        }
        if (input.plannedEnd() != null)
            throw new ServiceException("节点期限由唯一专家或牵头专家维护");
        if (Set.of("INVITED", "PROPOSED", "REQUESTED", "STALE").contains(c.status())
                && !collaboration.cancel(JSON.parseObject(mapper.requestPayload(id), ReplacementRequest.class)))
            throw new ServiceException("请先取得取消回执");
        mapper.closeCase(id, "CONTINUED", input.decision(), input.plannedEnd());
        if (workflowStore != null) {
            var ids = workflowStore.db
                    .queryForList("select issue_id from expert_service_issue where case_id=?", String.class, id);
            for (String issue : ids) {
                workflowStore.db
                        .update("update expert_service_issue set issue_status='RESOLVED' where issue_id=?", issue);
                workflowStore.db.update(
                        "insert into expert_service_issue_event(issue_id,event_type,note,operator_name,event_time) values(?,'CONTINUE',?,?,?)",
                        issue, input.decision(), operator.username(), workflowStore.now());
                workflowStore.finishIssue(issue);
            }
        }
        audit(orderId, "EXECUTION_CONTINUED", "已记录继续执行决定：" + c.nodeCode());
        return find(orderId, id);
    }

    @Transactional
    public void prepareReplacement(String orderId, String id) {
        var task = lockedTask(orderId, "BUSINESS");
        var c = find(orderId, id);
        if (Set.of("REQUESTED", "INVITED", "PROPOSED", "CONFIRMING", "HANDED_OVER").contains(c.status())) {
            return;
        }
        if (Set.of("VERIFIED", "STALE").contains(c.status())) {
            var old = expert(task, c.originalUserId());
            if (mapper.cases(orderId).stream().anyMatch(other -> c.originalUserId().equals(other.originalUserId())
                    && Set.of("REQUESTED", "INVITED", "PROPOSED", "CONFIRMING", "CANCEL_PENDING", "STALE")
                            .contains(other.status())
                    && !id.equals(other.caseId()))) {
                throw new ServiceException("该专家已有待处理的重排请求，请查看原请求");
            }
            if (task.getNodes().stream().noneMatch(n -> Objects.equals(n.getResponsibleUserId(), old.getUserId())
                    && !"COMPLETED".equals(n.getNodeStatus()))) {
                throw new ServiceException("该专家已经没有待交接节点");
            }
            var requestId = mapper.requestPayload(id) == null ? id : UUID.randomUUID().toString();
            if ("STALE".equals(c.status())) {
                var previous = JSON.parseObject(mapper.requestPayload(id), ReplacementRequest.class);
                if (!collaboration.cancel(previous))
                    throw new ServiceException("旧请求尚未取消，请稍后重试");
                requestId = UUID.randomUUID().toString();
            }
            var snapshot = replacementRequest(task, c, old, requestId, operator.userId());
            mapper.saveRequest(id, JSON.toJSONString(snapshot));
            audit(orderId, "REPLACEMENT_REQUESTED",
                    "重排请求 " + requestId + "，原专家 " + c.originalUserId() + "，依据分工 " + task.getDivisionVersion());
        } else {
            throw new ServiceException("已结束的核实记录无法申请重排");
        }
    }

    /** 保存请求的事务已提交，断电或接收超时后沿用同一份请求。 */
    @Transactional
    public CaseRecord requestReplacement(String orderId, String id) {
        lockedTask(orderId, "BUSINESS");
        return deliverPending(orderId, id);
    }

    @Transactional
    public CaseRecord deliverPending(String orderId, String id) {
        mapper.lockOrder(orderId);
        var c = find(orderId, id);
        if (!"REQUESTED".equals(c.status())
                || !EXECUTING.contains(taskMapper.selectById(orderId).getExecutionStatus()))
            return c;
        if (localArrangement())
            return c;
        var request = JSON.parseObject(mapper.requestPayload(id), ReplacementRequest.class);
        Proposal proposal;
        try {
            proposal = collaboration.request(request);
        } catch (RuntimeException failure) {
            mapper.delivery(id, "重新安排接口暂不可用，可使用原请求号重试", null);
            return find(orderId, id);
        }
        if (proposal == null) {
            mapper.delivery(id, "已送达，等待安排服务提供方案", null);
        } else if (!validProposal(proposal, request)) {
            mapper.delivery(id, "安排服务返回无效方案，请核实后重试", null);
        } else {
            externalProposal(orderId,c,request,proposal);
            taskMapper.insertTimeline(orderId, "EXECUTION", "REPLACEMENT_PROPOSED",
                    "安排服务返回接续方案 " + proposal.planId(), 0L, "安排服务");
        }
        return find(orderId, id);
    }

    private ReplacementRequest replacementRequest(ServiceTask task, CaseRecord c, ServiceTaskMember old,
            String requestId, Long decisionBy) {
        var evidence = new Evidence(c.nodeCode(), c.reason(), c.contact(), c.facts(), c.completedWork(),
                c.remainingWork());
        var nodes = task.getNodes().stream().map(n -> new NodeWork(n.getNodeCode(), n.getResponsibleUserId(),
                n.getProgressPercent(), n.getPlannedEnd(), n.getVersion())).toList();
        var materials = task.getMaterials().stream().map(m -> new Material(m.getNodeCode(), m.getFileId(),
                m.getFileVersion(), m.getContentHash())).toList();
        var members = task.getMembers().stream().filter(m -> "ACTIVE".equals(m.getMemberStatus()))
                .map(m -> new DivisionMember(m.getUserId(), m.getExpertId(), m.getResponsibility(),
                        m.getDivisionVersion()))
                .toList();
        return new ReplacementRequest(requestId, task.getOrderId(), task.getTaskId(), task.getOrganizationId(),
                task.getDispatchId(), task.getScheduleId(), task.getDivisionVersion(), c.originalUserId(),
                old.getExpertId(), old.getResponsibility(), decisionBy, evidence, task.getPlannedEnd(),
                task.getApprovedBudget(), nodes, materials, members);
    }

    public List<java.util.Map<String, Object>> successorChoices(String orderId) {
        var task = tasks.requireSection(orderId, "coordination");
        if (!tasks.hasDuty(task, "BUSINESS"))
            throw new ServiceException("仅经办可选择接续专家", 403);
        return candidates(task);
    }

    private List<java.util.Map<String, Object>> candidates(ServiceTask task) {
        var now = workflowStore.now();
        return candidates(task.getOrganizationId()).stream()
                .filter(u -> task.getMembers().stream().noneMatch(
                        m -> "ACTIVE".equals(m.getMemberStatus()) && !EXPERT.contains(m.getResponsibility())
                                && Objects.equals(m.getUserId(), u.get("userId"))))
                .filter(u -> availability.replacementReason((Long) u.get("userId"), task.getOrderId(),
                        task.getPlannedStart(), task.getPlannedEnd(), now) == null)
                .toList();
    }

    private List<java.util.Map<String, Object>> candidates(long organization) {
        return workflowStore.db.query(ServicePreparationService.EXPERTS,
                (r, n) -> java.util.Map.<String, Object>of(
                        "userId", r.getLong("user_id"), "realName", r.getString("real_name"), "expertId",
                        r.getString("approved_id")),
                organization, "expert");
    }

    @Transactional
    public CaseRecord invite(String order, String id, Long user) {
        var task = lockedTask(order, "BUSINESS");
        if (!localArrangement())
            throw new ServiceException("本次接续由安排系统派单");
        var c = find(order, id);
        if ("INVITED".equals(c.status())) {
            var req = request(id);
            if (workflowStore.exists(
                    "select count(*) from expert_service_replacement_invitation where request_id=? and user_id=? and reply_status='PENDING'",
                    req.requestId(), user))
                return c;
            throw new ServiceException("已有有效邀请，请先取消");
        }
        if (!Set.of("VERIFIED", "REQUESTED", "STALE").contains(c.status()))
            throw new ServiceException("该异常当前不能邀请专家");
        if (Objects.equals(user, c.originalUserId()))
            throw new ServiceException("请选择其他专家");
        var candidate = candidates(task).stream().filter(u -> Objects.equals(u.get("userId"), user)).findFirst()
                .orElseThrow(() -> new ServiceException("请选择本机构接单状态正常且剩余服务时段可用的专家"));
        prepareReplacement(order, id);
        var req = request(id);
        var store = workflowStore;
        var now = store.now();
        store.db.update(
                """
            insert into expert_service_replacement_invitation(invitation_id,case_id,request_id,order_id,user_id,expert_id,
            responsibility,remaining_work,invited_by,invited_at,expires_at,reply_status) values(?,?,?,?,?,?,?,?,?,?,?,'PENDING')
            """,
                UUID.randomUUID().toString(), id, req.requestId(), order, user, candidate.get("expertId"),
                req.responsibility(),
                c.remainingWork(), operator.userId(), now, now.plusHours(Math.max(1, replyHours)));
        mapper.closeCase(id, "INVITED", "已邀请 " + candidate.get("realName") + "，等待本人答复", null);
        audit(order, "REPLACEMENT_INVITED", "已邀请 " + candidate.get("realName") + " 接续 " + c.nodeCode());
        return find(order, id);
    }

    private ReplacementRequest request(String id) {
        return JSON.parseObject(mapper.requestPayload(id), ReplacementRequest.class);
    }

    public List<java.util.Map<String, Object>> invitations() {
        var store = workflowStore;
        var now = store.now();
        var columnMapper = new org.springframework.jdbc.core.ColumnMapRowMapper();
        var list = store.db.query(
                """
            select i.invitation_id,i.order_id,i.case_id,i.responsibility,i.invited_at,i.expires_at,
            i.reply_status,i.reply_note,i.replied_at,i.cancelled_at,i.effective_at,o.work_order_no,o.service_type,
            o.planned_start,o.planned_end,o.execution_status,c.case_status,n.node_name,
            u.nick_name as business_operator_name,case when i.expires_at<=? then 1 else 0 end as past_deadline
            from expert_service_replacement_invitation i join expert_service_coordination c on c.case_id=i.case_id and c.order_id=i.order_id
            join expert_service_order o on o.order_id=i.order_id left join sys_user u on u.user_id=i.invited_by
            left join expert_service_node n on n.order_id=i.order_id and n.node_code=c.node_code
            where i.user_id=? and o.organization_id=? order by i.invited_at desc,i.invitation_id
            """,
                (rs, index) -> {
                    var row = columnMapper.mapRow(rs, index);
                    row.put("planned_start", WorkflowIssueService.time(rs, "planned_start"));
                    row.put("planned_end", WorkflowIssueService.time(rs, "planned_end"));
                    return row;
                }, now, operator.userId(), operator.organizationId());
        for (var i : list) {
            boolean pending = "PENDING".equals(i.get("reply_status"));
            boolean expired = ((Number) i.get("past_deadline")).intValue() != 0;
            i.put("expired", pending && expired);
            boolean canReply = pending && !expired && i.get("cancelled_at") == null && "INVITED".equals(i.get("case_status"))
                    && EXECUTING.contains(i.get("execution_status"));
            String reason = canReply && localArrangement() ? availability.replacementReason(operator.userId(),
                    (String) i.get("order_id"), (LocalDateTime) i.get("planned_start"), (LocalDateTime) i.get("planned_end"), now) : null;
            i.put("canReply", canReply);
            i.put("canAccept", canReply && reason == null);
            i.put("availabilityReason", reason);
        }
        return list;
    }

    @Transactional
    public void replyInvitation(String order, String invitation, InvitationDecision input) {
        var organization = mapper.lockOrder(order);
        if (!Objects.equals(organization, operator.organizationId()))
            throw new ServiceException("无权回复该邀请", 403);
        var store = workflowStore;
        var rows = store.db.queryForList(
                "select * from expert_service_replacement_invitation where order_id=? and invitation_id=? and user_id=?",
                order, invitation, operator.userId());
        if (rows.isEmpty())
            throw new ServiceException("只能回复本人邀请", 403);
        if (input == null || input.accepted() == null)
            throw new ServiceException("请选择接受或拒绝");
        String note = Objects.toString(input.note(), "").trim();
        if (!input.accepted())
            required(note, 1000, "拒绝原因");
        else if (note.length() > 1000)
            throw new ServiceException("回复说明最多1000字");
        String decision = input.accepted() ? "ACCEPTED" : "DECLINED";
        var row = rows.getFirst();
        if (row.get("cancelled_at") != null)
            throw new ServiceException("该邀请已取消");
        if (decision.equals(row.get("reply_status")) && Objects.equals(note, row.get("reply_note"))) {
            if (input.accepted() && row.get("effective_at") == null)
                consent.accept(ServiceInvitationConsent.Kind.REPLACEMENT, invitation);
            return;
        }
        var id = row.get("case_id").toString();
        var c = find(order, id);
        var req = request(id);
        var task = taskMapper.selectById(order);
        if (!"PENDING".equals(row.get("reply_status")) || !"INVITED".equals(c.status())
                || !Objects.equals(req.requestId(), row.get("request_id"))
                || !EXECUTING.contains(task.getExecutionStatus()))
            throw new ServiceException("该邀请已失效或已答复");
        if (store.exists(
                "select count(*) from expert_service_replacement_invitation where invitation_id=? and expires_at<=?",
                invitation, store.now()))
            throw new ServiceException("邀请答复期限已过");
        if (candidates(organization).stream().noneMatch(u -> Objects.equals(u.get("userId"), operator.userId())
                && Objects.equals(u.get("expertId"), row.get("expert_id"))))
            throw new ServiceException("受邀专家的账号或身份已变化", 403);
        if (input.accepted() && localArrangement()) {
            String reason = availability.replacementReason(operator.userId(), order,
                    task.getPlannedStart(), task.getPlannedEnd(), store.now());
            if (reason != null)
                throw new ServiceException("当前无法接受接续邀请：" + reason);
        }
        if (input.accepted())
            consent.accept(ServiceInvitationConsent.Kind.REPLACEMENT, invitation);
        store.db.update(
                "update expert_service_replacement_invitation set reply_status=?,reply_note=?,replied_at=? where invitation_id=?",
                decision, note, store.now(), invitation);
        if (input.accepted()) {
            Proposal plan = localArrangement() ? new LocalServiceArrangement(store).request(req)
                    : new Proposal(c.planId(), c.divisionVersion(), c.successorUserId(), c.successorExpertId());
            mapper.delivery(id, "接续专家已接受邀请，等待经办确认交接", plan);
        } else
            mapper.closeCase(id, "VERIFIED", note, null);
        audit(order, input.accepted() ? "REPLACEMENT_ACCEPTED" : "REPLACEMENT_DECLINED",
                operator.username() + (input.accepted() ? " 接受接续邀请" : " 拒绝接续邀请：" + note));
    }

    @Transactional
    public void expireInvitation(String order, String invitation) {
        mapper.lockOrder(order);
        var store = workflowStore;
        var ids = store.db.queryForList(
                "select case_id from expert_service_replacement_invitation where order_id=? and invitation_id=? and reply_status='PENDING' and expires_at<=?",
                String.class, order, invitation, store.now());
        if (ids.isEmpty())
            return;
        store.db.update(
                "update expert_service_replacement_invitation set reply_status='EXPIRED' where invitation_id=?",
                invitation);
        if ("INVITED".equals(find(order, ids.getFirst()).status()) && store.exists(
                "select count(*) from expert_service_replacement_invitation where invitation_id=? and request_id=?",
                invitation, request(ids.getFirst()).requestId()))
            mapper.closeCase(ids.getFirst(), "VERIFIED", "接续邀请已超时，请重新选人", null);
        taskMapper.insertTimeline(order, "EXECUTION", "REPLACEMENT_EXPIRED", "接续专家未在期限内回复", 0L, "安排服务");
    }

    @Override
    @Transactional
    public void receiveArrangement(String order, long sourceOrganization, ArrangementEvent event) {
        if (!Objects.equals(mapper.lockOrder(order), sourceOrganization))
            throw new ServiceException("安排回执与工单组织不一致", 403);
        if (event == null || !valid(event.requestId(), 36) || !valid(event.eventId(), 100))
            throw new ServiceException("安排事件不完整");
        var prior = workflowStore.db.queryForList(
                "select case_id from expert_service_exchange where source_kind='REPLACEMENT' and order_id=? and event_id=?",
                String.class, order, event.eventId());
        String id = prior.isEmpty() ? mapper.cases(order).stream().map(CaseRecord::caseId).filter(caseId -> {
            var req = request(caseId);
            return req != null && event.requestId().equals(req.requestId());
        }).findFirst().orElseThrow(() -> new ServiceException("未找到对应的接续请求")) : prior.getFirst();
        receiveArrangement(order, id, sourceOrganization, event);
    }

    private void receiveArrangement(String order, String id, long sourceOrganization, ArrangementEvent event) {
        if (event.type() == null)
            throw new ServiceException("请提供安排事件类型");
        var store = workflowStore;
        var hash = ServiceTaskService.fingerprint(event);
        var seen = store.db.queryForList(
                "select payload_hash from expert_service_exchange where source_kind='REPLACEMENT' and event_id=? and order_id=? and case_id=?",
                String.class, event.eventId(), order, id);
        if (!seen.isEmpty()) {
            if (!seen.getFirst().equals(hash))
                throw new ServiceException("相同安排事件的内容不一致");
            return;
        }
        var c = find(order, id);
        var req = request(id);
        boolean live = EXECUTING.contains(taskMapper.selectById(order).getExecutionStatus());
        boolean cancellation = "CANCEL_PENDING".equals(c.status()) && "CANCELLED".equals(event.type());
        if (localArrangement() || req == null || !Objects.equals(req.requestId(), event.requestId())
                || (!live && !cancellation))
            throw new ServiceException("安排事件与当前有效请求不一致");
        switch (event.type()) {
        case "PROPOSAL" -> {
            if (event.proposal() == null || !validProposal(event.proposal(), req))
                throw new ServiceException("接续方案内容不完整");
            if ("REQUESTED".equals(c.status()))
                externalProposal(order,c,req,event.proposal());
            else if (!Set.of("INVITED", "PROPOSED", "CONFIRMING", "HANDED_OVER").contains(c.status()) ||
                    !event.proposal().equals(new Proposal(c.planId(), c.divisionVersion(), c.successorUserId(),
                            c.successorExpertId())))
                throw new ServiceException("接续方案与当前请求不一致");
        }
        case "CONFIRMATION" -> {
            var receipt = event.confirmation();
            if (receipt == null || !Objects.equals(req.requestId(), receipt.requestId())
                    || !Objects.equals(c.planId(), receipt.planId()) ||
                    !Objects.equals(c.divisionVersion(), receipt.divisionVersion())
                    || !Set.of("CONFIRMED", "REJECTED").contains(Objects.toString(receipt.status(), "")))
                throw new ServiceException("交接回执与确认请求不一致");
            if ("CONFIRMING".equals(c.status())) {
                var result = applyReceipt(order, id, c, req, receipt);
                if ("CONFIRMING".equals(result.status()))
                    throw new ServiceException("本地版本不匹配，回执尚未应用");
            } else if (!("CONFIRMED".equals(receipt.status()) && "HANDED_OVER".equals(c.status())) &&
                    !("REJECTED".equals(receipt.status()) && "STALE".equals(c.status())))
                throw new ServiceException("当前状态不能接受该交接回执");
        }
        case "NO_SOLUTION", "CANCELLED" -> {
            if (!Set.of("REQUESTED", "PROPOSED", "STALE").contains(c.status()) && !cancellation)
                throw new ServiceException("当前请求不能关闭");
            mapper.closeCase(id, live ? "VERIFIED" : "CANCELLED",
                    "NO_SOLUTION".equals(event.type()) ? "安排服务未找到接续专家" : "安排服务已撤销方案", null);
        }
        default -> throw new ServiceException("未知安排事件");
        }
        store.db.update(
                "insert into expert_service_exchange(source_kind,event_id,order_id,case_id,request_id,payload_hash) values('REPLACEMENT',?,?,?,?,?)",
                event.eventId(), order, id, event.requestId(), hash);
        taskMapper.insertTimeline(order, "EXECUTION", "ARRANGEMENT_RECEIVED",
                "收到安排服务事件 " + event.type() + " / " + event.eventId(), 0L, "安排服务");
    }

    private void externalProposal(String order, CaseRecord c, ReplacementRequest req, Proposal p) {
        var store = workflowStore;
        var time = store.now();
        mapper.delivery(c.caseId(), "接续方案已到达，等待专家补签查阅确认", p);
        store.db.update("""
                insert into expert_service_replacement_invitation(invitation_id,case_id,request_id,order_id,user_id,expert_id,
                responsibility,remaining_work,invited_by,invited_at,expires_at,reply_status) values(?,?,?,?,?,?,?,?,?,?,?,'PENDING')
                """,UUID.randomUUID().toString(),c.caseId(),req.requestId(),order,p.successorUserId(),p.successorExpertId(),
                req.responsibility(),c.remainingWork(),req.decisionBy(),time,time.plusHours(Math.max(1,replyHours)));
        mapper.closeCase(c.caseId(),"INVITED","安排已生效，待接续专家确认保密协议和需求材料",null);
    }

    private void requireConsent(String order,CaseRecord c,ReplacementRequest req) {
        var ids=workflowStore.db.queryForList("select invitation_id from expert_service_replacement_invitation where order_id=? and request_id=? and user_id=? and cancelled_at is null and reply_status='ACCEPTED'",
                String.class,order,req.requestId(),c.successorUserId());
        if (ids.size()!=1) throw new ServiceException("接续专家须先签署、查阅并接受当前邀请");
        consent.verifyAccepted(ServiceInvitationConsent.Kind.REPLACEMENT,ids.getFirst(),c.successorUserId());
    }

    private boolean validProposal(Proposal p, ReplacementRequest r) {
        return valid(p.planId(), 64) && valid(p.divisionVersion(), 64)
                && !Objects.equals(r.divisionVersion(), p.divisionVersion())
                && valid(p.successorExpertId(), 64) && !Objects.equals(r.originalExpertId(), p.successorExpertId())
                && p.successorUserId() != null && p.successorUserId() > 0
                && !Objects.equals(r.originalUserId(), p.successorUserId());
    }

    private ReplacementRequest handoffScope(ReplacementRequest r) {
        var nodes = r.nodes().stream().filter(n -> Objects.equals(n.responsibleUserId(), r.originalUserId()))
                .toList();
        var codes = nodes.stream().map(NodeWork::nodeCode).collect(java.util.stream.Collectors.toSet());
        var materials = r.materials().stream().filter(m -> codes.contains(m.nodeCode())).toList();
        return new ReplacementRequest(r.requestId(), r.orderId(), r.taskId(), r.organizationId(), r.dispatchId(),
                r.scheduleId(), r.divisionVersion(), r.originalUserId(), r.originalExpertId(), r.responsibility(),
                r.decisionBy(), r.evidence(), r.plannedEnd(), r.approvedBudget().stripTrailingZeros(), nodes,
                materials, r.members());
    }

    @Transactional
    public CaseRecord confirmSelectedPlan(String order, String id, Handoff handoff) {
        lockedTask(order, "BUSINESS");
        var c = find(order, id);
        if (handoff == null || !valid(handoff.planId(), 64) || !Objects.equals(c.planId(), handoff.planId()) ||
                !Objects.equals(c.divisionVersion(), handoff.divisionVersion()))
            throw new ServiceException("接续方案已变化，请刷新后核对交接");
        return beginConfirmation(order, id, handoff.note());
    }

    @Transactional
    public CaseRecord beginConfirmation(String orderId, String id, String note) {
        var task = lockedTask(orderId, "BUSINESS");
        var c = find(orderId, id);
        required(note, 1000, "交接确认说明");
        if (Set.of("CONFIRMING", "HANDED_OVER").contains(c.status()))
            return c;
        if (!"PROPOSED".equals(c.status()))
            throw new ServiceException("请先取得有效接续方案");
        var request = JSON.parseObject(mapper.requestPayload(id), ReplacementRequest.class);
        requireConsent(orderId,c,request);
        var old = expert(task, c.originalUserId());
        var current = replacementRequest(task, c, old, request.requestId(), request.decisionBy());
        if (!handoffScope(request).equals(handoffScope(current))) {
            mapper.closeCase(id, "STALE", "节点、分工、材料或期限已变更，请刷新方案", null);
            return find(orderId, id);
        }
        if (localArrangement()
                && candidates(task).stream().noneMatch(u -> Objects.equals(u.get("userId"), c.successorUserId())
                        && Objects.equals(u.get("expertId"), c.successorExpertId()))) {
            mapper.closeCase(id, "STALE", "接续专家身份、接单状态或可用时段已变化，请重新选人", null);
            return find(orderId, id);
        }
        if (task.getMembers().stream().anyMatch(m -> m.getExpertId() != null && (Objects.equals(m.getUserId(),
                c.successorUserId()) != Objects.equals(m.getExpertId(), c.successorExpertId()))))
            throw new ServiceException("接续专家身份与历史任职不一致");
        if (workflowStore != null && workflowStore.exists(
                "select count(*) from expert_service_change_request where order_id=? and state='PENDING'", orderId))
            throw new ServiceException("正式调整请求待回执，请先完成该调整");
        if (mapper.cases(orderId).stream()
                .anyMatch(other -> !other.caseId().equals(id) && "CONFIRMING".equals(other.status())))
            throw new ServiceException("已有另一正式安排确认结果待回执");
        mapper.closeCase(id, "CONFIRMING", note, null);
        return find(orderId, id);
    }

    @Transactional
    public CaseRecord handoff(String orderId, String id, String note) {
        lockedTask(orderId, "BUSINESS");
        var c = find(orderId, id);
        if ("HANDED_OVER".equals(c.status()))
            return c;
        if (!"CONFIRMING".equals(c.status()))
            throw new ServiceException("请先提交交接确认意向");
        return resolveConfirmation(orderId, id, false);
    }

    @Transactional
    public CaseRecord cancelReplacement(String orderId, String id) {
        lockedTask(orderId, "BUSINESS");
        var c = find(orderId, id);
        if ("CANCELLED".equals(c.status())
                || ("VERIFIED".equals(c.status()) && "原方案已取消，等待重新安排".equals(c.decision())))
            return c;
        if (!Set.of("REQUESTED", "INVITED", "PROPOSED", "STALE").contains(c.status()))
            throw new ServiceException("当前状态不能取消重排");
        mapper.closeCase(id, "CANCEL_PENDING", "经办申请取消本次安排", null);
        settleCancellation(orderId, id);
        audit(orderId, "REPLACEMENT_CANCEL_REQUESTED",
                "经办申请取消 " + id + " / " + Objects.toString(c.planId(), "待安排"));
        return find(orderId, id);
    }

    @Transactional
    public void settleCancellation(String order, String id) {
        mapper.lockOrder(order);
        var c = find(order, id);
        if (!"CANCEL_PENDING".equals(c.status()))
            return;
        boolean cancelled;
        try {
            cancelled = collaboration.cancel(request(id));
        } catch (RuntimeException unavailable) {
            cancelled = false;
        }
        if (!cancelled) {
            mapper.delivery(id, "等待安排服务确认取消", null);
            return;
        }
        boolean live = EXECUTING.contains(taskMapper.selectById(order).getExecutionStatus());
        mapper.closeCase(id, live ? "VERIFIED" : "CANCELLED", live ? "原方案已取消，等待重新安排" : "安排服务已确认取消", null);
        taskMapper.insertTimeline(order, "EXECUTION", "REPLACEMENT_CANCELLED", "安排服务已确认取消 " + id, 0L, "安排服务");
    }

    @Transactional
    public CaseRecord resolveConfirmation(String orderId, String id, boolean queryFirst) {
        mapper.lockOrder(orderId);
        var c = find(orderId, id);
        var task = taskMapper.selectById(orderId);
        if (!"CONFIRMING".equals(c.status())
                || !EXECUTING.contains(task.getExecutionStatus()))
            return c;
        if (localArrangement()) {
            String reason = availability.replacementReason(c.successorUserId(), orderId,
                    task.getPlannedStart(), task.getPlannedEnd(), workflowStore.now());
            if (reason != null) {
                mapper.closeCase(id, "STALE", "接续专家不可用，请重新选人：" + reason, null);
                return find(orderId, id);
            }
        }
        var request = JSON.parseObject(mapper.requestPayload(id), ReplacementRequest.class);
        var proposal = new Proposal(c.planId(), c.divisionVersion(), c.successorUserId(), c.successorExpertId());
        Confirmation receipt;
        try {
            receipt = queryFirst ? collaboration.query(request, proposal)
                    : collaboration.confirm(request, proposal);
            if (queryFirst && (receipt == null || "NOT_FOUND".equals(receipt.status())))
                receipt = collaboration.confirm(request, proposal);
        } catch (RuntimeException pending) {
            receipt = null;
        }
        return applyReceipt(orderId, id, c, request, receipt);
    }

    private CaseRecord applyReceipt(String orderId, String id, CaseRecord c, ReplacementRequest request,
            Confirmation receipt) {
        if (receipt == null || !Objects.equals(request.requestId(), receipt.requestId())
                || !Objects.equals(c.planId(), receipt.planId())
                || !Objects.equals(c.divisionVersion(), receipt.divisionVersion())
                || !Set.of("CONFIRMED", "REJECTED").contains(Objects.toString(receipt.status(), ""))) {
            mapper.delivery(id, "确认结果待查询，将按原请求号重试", null);
            return find(orderId, id);
        }
        if ("REJECTED".equals(receipt.status())) {
            mapper.closeCase(id, "STALE", "接续方案未生效，请重新获取方案", null);
            return find(orderId, id);
        }
        var task = taskMapper.selectById(orderId);
        if (!Objects.equals(task.getDivisionVersion(), request.divisionVersion())
                || !EXECUTING.contains(task.getExecutionStatus())) {
            mapper.delivery(id, "收到回执但本地安排版本不匹配，等待安排系统核对", null);
            return find(orderId, id);
        }
        requireConsent(orderId,c,request);
        task.setMembers(taskMapper.selectMembers(orderId));
        String note = c.decision();
        var old = expert(task, c.originalUserId());
        if (task.getMembers().stream().anyMatch(m -> m.getExpertId() != null
                && (Objects.equals(m.getUserId(), c.successorUserId()) != Objects.equals(m.getExpertId(),
                        c.successorExpertId())))) {
            throw new ServiceException("接续专家的用户标识与权威专家标识不一致");
        }
        var transferred = taskMapper.selectNodes(orderId).stream()
                .filter(n -> Objects.equals(n.getResponsibleUserId(), old.getUserId())
                        && !"COMPLETED".equals(n.getNodeStatus()))
                .toList();
        if (mapper.transfer(orderId, old.getUserId(), c.successorUserId()) == 0) {
            throw new ServiceException("原专家没有待交接节点");
        }
        for (var member : task.getMembers()) {
            if (!Objects.equals(member.getUserId(), old.getUserId()) || !"ACTIVE".equals(member.getMemberStatus())
                    || !EXPERT.contains(member.getResponsibility()))
                continue;
            mapper.retire(orderId, member.getMemberId());
            var duty = member.getResponsibility();
            boolean successorHasDuty = task.getMembers().stream()
                    .anyMatch(m -> Objects.equals(m.getUserId(), c.successorUserId())
                            && duty.equals(m.getResponsibility())
                            && "ACTIVE".equals(m.getMemberStatus()));
            if (!successorHasDuty) {
                var successor = new ServiceTaskMember();
                successor.setOrderId(orderId);
                successor.setUserId(c.successorUserId());
                successor.setExpertId(c.successorExpertId());
                successor.setResponsibility(duty);
                successor.setMemberStatus("ACTIVE");
                successor.setDivisionVersion(c.divisionVersion());
                successor.setJoinedTime(
                        workflowStore == null ? LocalDateTime.now() : workflowStore.now());
                taskMapper.insertMember(successor);
            }
        }
        mapper.acceptDivision(orderId, c);
        mapper.closeCase(id, "HANDED_OVER", note, null);
        mapper.closeRelated(orderId, old.getUserId(), id, "经办已确认该专家全部剩余工作交接，关联记录：" + id);
        if (workflowStore != null) {
            workflowStore.db.update(
                    "update expert_service_coordination set original_member_id=? where case_id=?", old.getMemberId(), id);
            var receiving = taskMapper.selectMembers(orderId).stream()
                    .filter(m -> "ACTIVE".equals(m.getMemberStatus()) && m.getUserId().equals(c.successorUserId())
                            && m.getResponsibility().equals(old.getResponsibility()))
                    .findFirst().orElseThrow();
            for (var node : taskMapper.selectNodes(orderId)) {
                boolean relevant = Objects.equals(node.getResponsibleUserId(), old.getUserId())
                        || transferred.stream().anyMatch(n -> n.getNodeCode().equals(node.getNodeCode()));
                if (relevant)
                    workflowStore.db.update(
                            """
                    insert into expert_service_material_grant(order_id,case_id,document_id,member_id)
                    select distinct r.order_id,?,d.file_id,? from expert_service_material_ref r
                    join expert_service_document d on d.order_id=r.order_id and d.file_id=r.file_id and d.file_version=r.file_version
                    where r.order_id=? and r.node_code=? and d.purpose='PROCESS'
                    """,
                            id, receiving.getMemberId(), orderId, node.getNodeCode());
            }
            for (var n : transferred) {
                workflowStore.db.update("update expert_service_node_assignment set ended_at=? where order_id=? and node_code=? and member_id=? and ended_at is null",
                        workflowStore.now(), orderId, n.getNodeCode(), old.getMemberId());
                workflowStore.db.update("""
                        insert into expert_service_node_assignment(order_id,node_code,member_id,duty,started_at,handoff_id)
                        values(?,?,?,'OWNER',?,?)
                        """, orderId, n.getNodeCode(), receiving.getMemberId(), workflowStore.now(), id);
                workflowStore.db.update("insert into expert_service_node_handoff values(?,?,?,?,?)",
                        orderId, n.getNodeCode(), id, receiving.getMemberId(), workflowStore.now());
            }
            var ids = workflowStore.db.queryForList(
                    "select issue_id from expert_service_issue where order_id=? and applicant_id=? and issue_status in ('PENDING','CONTACTED','PAUSED','REPLACING','AWAITING_ADJUSTMENT')",
                    String.class, orderId, old.getUserId());
            for (String issue : ids) {
                workflowStore.db.update(
                        "update expert_service_issue set issue_status='HANDED_OVER',decided=1 where issue_id=?",
                        issue);
                workflowStore.finishIssue(issue);
            }
            workflowStore.notify(orderId, null, old.getUserId(), "交接已确认，可申报费用", "按本次任职办理结算", "finance");
        }
        taskMapper.insertTimeline(orderId, "EXECUTION", "HANDOFF_CONFIRMED", "已收到接续回执，剩余节点已交接",
                request.decisionBy(), "安排服务");
        return find(orderId, id);
    }

    @org.springframework.beans.factory.annotation.Autowired
    ServiceReportService reports;

    @Override
    public void receiveReport(String orderId, Long sourceOrganizationId, ReportEvent event) {
        if (event == null || event.source() == null || event.occurredAt() == null)
            throw new ServiceException("报告回调必须提供来源和事实时间");
        reports.receive(orderId, sourceOrganizationId, event);
    }

    public List<java.util.Map<String, Object>> manifest(String order) {
        var task = tasks.requireSection(order, "coordination");
        boolean manage = tasks.hasDuty(task, "BUSINESS");
        return workflowStore.db.queryForList(
                """
            select g.case_id as caseId,d.file_id as fileId,d.file_version as fileVersion,d.file_name as fileName,
            d.uploaded_by as author,d.uploaded_time as createdTime,d.node_code as nodeCode from expert_service_material_grant g
            join expert_service_document d on d.file_id=g.document_id and d.order_id=g.order_id
            join expert_service_member m on m.member_id=g.member_id and m.order_id=g.order_id
            where g.order_id=? and (?=1 or (m.user_id=? and m.member_status='ACTIVE'))
            union all
            select distinct c.case_id,d.file_id,d.file_version,d.file_name,d.uploaded_by,d.uploaded_time,d.node_code
            from expert_service_coordination c join expert_service_node n on n.order_id=c.order_id and n.responsible_user_id=c.original_user_id
            join expert_service_material_ref r on r.order_id=n.order_id and r.node_code=n.node_code
            join expert_service_document d on d.order_id=r.order_id and d.file_id=r.file_id and d.file_version=r.file_version
            where c.order_id=? and ?=1 and c.case_status in ('VERIFIED','REQUESTED','INVITED','PROPOSED','CONFIRMING','STALE') and d.purpose='PROCESS'
            order by createdTime
            """,
                order, manage ? 1 : 0, operator.userId(), order, manage ? 1 : 0);
    }

    private ServiceTask lockedTask(String orderId, String duty) {
        mapper.lockOrder(orderId);
        var task = tasks.authorizedTask(orderId);
        if (!hasDuty(task, duty))
            throw new ServiceException("当前用户无此工单办理职责", 403);
        if ("BUSINESS".equals(duty) && !EXECUTING.contains(task.getExecutionStatus())) {
            throw new ServiceException("工单已归档，无法变更执行计划或交接");
        }
        return task;
    }

    private boolean hasDuty(ServiceTask task, String duty) {
        return task.getMembers().stream().anyMatch(m -> Objects.equals(m.getUserId(), operator.userId())
                && duty.equals(m.getResponsibility()) && "ACTIVE".equals(m.getMemberStatus()));
    }

    private ServiceTaskMember expert(ServiceTask task, Long user) {
        return task.getMembers().stream().filter(m -> Objects.equals(m.getUserId(), user)
                && EXPERT.contains(m.getResponsibility()) && "ACTIVE".equals(m.getMemberStatus()))
                .findFirst().orElseThrow(() -> new ServiceException("原专家已不在当前有效安排中"));
    }

    private CaseRecord find(String orderId, String id) {
        var c = mapper.findCase(orderId, id);
        if (c == null)
            throw new ServiceException("本工单没有此异常记录");
        return c;
    }

    private void audit(String orderId, String type, String note) {
        taskMapper.insertTimeline(orderId, "EXECUTION", type, note, operator.userId(), operator.username());
    }

    private static boolean valid(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }

    private static void required(String value, int max, String field) {
        if (!valid(value, max))
            throw new ServiceException(field + "不能为空且不能超过 " + max + " 字");
    }
}
