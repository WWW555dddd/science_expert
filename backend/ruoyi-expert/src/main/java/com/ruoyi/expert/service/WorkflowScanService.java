package com.ruoyi.expert.service;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import com.ruoyi.expert.mapper.ServiceTaskMapper;

@Service
public class WorkflowScanService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(WorkflowScanService.class);
    private final WorkflowStore store;
    private final ServiceTaskMapper tasks;
    private final TransactionTemplate transactions;
    private final long startHours, stalledHours;

    public WorkflowScanService(WorkflowStore store, ServiceTaskMapper tasks, TransactionTemplate transactions,
            @Value("${expert.service.start-grace-hours:24}") long startHours,
            @Value("${expert.service.stalled-hours:48}") long stalledHours) {
        this.store = store;
        this.tasks = tasks;
        this.transactions = transactions;
        this.startHours = startHours;
        this.stalledHours = stalledHours;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ServiceCoordinationService coordination;
    @org.springframework.beans.factory.annotation.Autowired
    private WorkflowArrangementService arrangements;
    @Scheduled(fixedDelayString = "${expert.service.scan-delay-ms:60000}")
    public void scan() {
        store.db.query(
                "select order_id,invitation_id from expert_service_replacement_invitation where cancelled_at is null and reply_status='PENDING' and expires_at<=?",
                (rs, i) -> List.of(rs.getString(1), rs.getString(2)), store.now())
                .forEach(row -> attempt(row.get(1), () -> coordination.expireInvitation(row.get(0), row.get(1))));
        if (!coordination.localArrangement()) {
            store.db.query("select order_id,case_id from expert_service_coordination where case_status='REQUESTED'",
                    (rs, i) -> List.of(rs.getString(1), rs.getString(2)))
                    .forEach(row -> attempt(row.get(1), () -> coordination.deliverPending(row.get(0), row.get(1))));
        }
        store.db.query(
                "select order_id,issue_id from expert_service_issue where issue_status in ('AWAITING_ADJUSTMENT','RESUME_PENDING')",
                (rs, i) -> List.of(rs.getString(1), rs.getString(2)))
                .forEach(row -> attempt(row.get(1), () -> arrangements.dispatch(row.get(0), row.get(1))));
        store.db.query(
                "select order_id,case_id from expert_service_coordination where case_status='CANCEL_PENDING'",
                (rs, i) -> List.of(rs.getString(1), rs.getString(2)))
                .forEach(row -> attempt(row.get(1), () -> coordination.settleCancellation(row.get(0), row.get(1))));
        store.db.query("select order_id,case_id from expert_service_coordination where case_status='CONFIRMING'",
                (rs, i) -> List.of(rs.getString(1), rs.getString(2)))
                .forEach(row -> attempt(row.get(1),
                        () -> coordination.resolveConfirmation(row.get(0), row.get(1), true)));
        for (String order : store.db.queryForList(
                "select order_id from expert_service_order where execution_status in ('IN_PROGRESS','WAIT_CONFIRM')",
                String.class))
            attempt(order, () -> transactions.executeWithoutResult(tx -> scanOrder(order)));
    }

    private void attempt(String id, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("工单流程扫描失败，下个周期重试 {}", id, e);
        }
    }

    void scanOrder(String order) {
        tasks.lockOrder(order);
        var task = tasks.selectById(order);
        if (task == null || !Set.of("WAIT_CONFIRM", "IN_PROGRESS").contains(task.getExecutionStatus()))
            return;
        var members = tasks.selectMembers(order);
        var paused = store.pausedNodes(order);
        var replacing = store.replacingExperts(order);
        for (var node : tasks.selectNodes(order)) {
            if ("COMPLETED".equals(node.getNodeStatus()))
                continue;
            var assignments = store.db.query(
                    "select h.member_id,h.accepted_time from expert_service_node_handoff h join expert_service_member m on h.member_id=m.member_id where h.order_id=? and h.node_code=? and m.member_status='ACTIVE' and m.user_id=? order by h.accepted_time desc,h.case_id desc limit 1",
                    (r, k) -> java.util.Map.entry(r.getLong(1), r.getTimestamp(2).toLocalDateTime()), order,
                    node.getNodeCode(), node.getResponsibleUserId());
            var assigned = assignments.isEmpty() ? null : assignments.getFirst();
            var owner = members.stream().filter(m -> assigned == null || m.getMemberId().equals(assigned.getKey()))
                    .filter(m -> node.getResponsibleUserId().equals(m.getUserId()) && m.getExpertId() != null
                            && "ACTIVE".equals(m.getMemberStatus()))
                    .findFirst().orElse(null);
            if (owner == null)
                continue;
            String code = node.getNodeCode();
            if (paused.contains(code))
                continue;
            if (replacing.contains(owner.getUserId()))
                continue;
            boolean successor = assigned != null || store.exists(
                    "select count(*) from expert_service_coordination where order_id=? and case_status='HANDED_OVER' and successor_user_id=? and division_version=?",
                    order, owner.getUserId(), owner.getDivisionVersion());
            var activity = store.db.queryForList(
                    "select activity_time from expert_service_member_activity where order_id=? and node_code=? and member_id=?",
                    LocalDateTime.class, order, code, owner.getMemberId());
            if (activity.isEmpty() && !successor)
                activity = store.db.queryForList(
                        "select activity_time from expert_service_node where order_id=? and node_code=? and activity_time is not null",
                        LocalDateTime.class, order, code);
            var accepted = assigned == null ? owner.getJoinedTime() : assigned.getValue();
            if (successor)
                activity = activity.stream().filter(a -> !a.isBefore(accepted)).toList();
            var last = activity.isEmpty() ? owner.getConfirmedTime() : activity.getFirst();
            var now = store.now();
            boolean started = (!successor && (node.getProgressPercent() > 0
                    || (node.getLatestSummary() != null && !node.getLatestSummary().isBlank())))
                    || !activity.isEmpty()
                    || store.exists(
                            "select count(*) from expert_service_material_ref where order_id=? and node_code=? and submitted_by=? and submitted_time>=?",
                            order, code, owner.getUserId(), successor ? accepted : task.getPlannedStart());
            LocalDateTime start = successor && accepted.isAfter(task.getPlannedStart()) ? accepted
                    : task.getPlannedStart();
            var resumed = store.db.queryForList(
                    "select max(e.event_time) from expert_service_issue_event e join expert_service_issue i on i.issue_id=e.issue_id join expert_service_issue_node n on n.issue_id=i.issue_id where i.order_id=? and i.applicant_id=? and n.node_code=? and e.event_type='RESUMED'",
                    LocalDateTime.class, order, owner.getUserId(), code).getFirst();
            if (resumed != null && resumed.isAfter(start))
                start = resumed;
            if (last != null && last.isBefore(start))
                last = start;
            if (!started && !now.isBefore(start.plusHours(startHours)))
                alert(order, code, owner.getMemberId(), owner.getUserId(), "LATE_START",
                        task.getPlannedStart().toString(), "任务超过启动宽限期，请核实启动情况");
            if (!now.isBefore(node.getPlannedEnd()) && (!successor || !now.isBefore(start.plusHours(startHours))))
                alert(order, code, owner.getMemberId(), owner.getUserId(), "OVERDUE",
                        node.getPlannedEnd().toString(), "节点已超过计划期限");
            if (started && last != null && !now.isBefore(last.plusHours(stalledHours)))
                alert(order, code, owner.getMemberId(), owner.getUserId(), "STALLED", last.toString(),
                        "长时间未更新，请核实当前进度");
            var lateContacts = store.db.queryForList(
                    """
                select e.event_id from expert_service_issue_event e join expert_service_issue i on i.issue_id=e.issue_id
                where i.order_id=? and i.node_code=? and i.member_id=? and i.issue_status in ('PENDING','CONTACTED','AWAITING_ADJUSTMENT')
                  and e.event_type='CONTACTED' and e.reply_deadline<=? and not exists(select 1 from expert_service_issue_event later
                  where later.issue_id=i.issue_id and later.event_id>e.event_id and later.event_type in ('CONTACTED','REPLIED'))
                order by e.event_id desc limit 1
                """,
                    Long.class, order, code, owner.getMemberId(), now);
            if (!lateContacts.isEmpty())
                alert(order, code, owner.getMemberId(), owner.getUserId(), "UNRESPONSIVE",
                        lateContacts.getFirst().toString(), "约定答复期限已过，请核实联系情况");
        }
    }

    private void alert(String order, String node, long member, long user, String kind, String cycle, String note) {
        if (store.exists("""
                select count(*) from expert_service_notice where subject_type='ORDER' and subject_id=?
                  and member_id=? and node_code=? and watch_kind=? and cycle_key=? and notice_kind='WATCH'
                """, order, member, node, kind, cycle))
            return;
        String notice = UUID.randomUUID().toString();
        store.db.update("""
                insert into expert_service_notice(notice_id,event_key,organization_id,subject_type,subject_id,user_id,
                  notice_kind,stage,section,title,description,created_time,is_read,state,member_id,node_code,watch_kind,cycle_key)
                select ?,?,organization_id,'ORDER',order_id,?,'WATCH','SCAN','coordination',?,?,?,1,'CLOSED',?,?,?,?
                from expert_service_order where order_id=?
                """, notice, "WATCH:" + notice, user, kind, note, store.now(), member, node, kind, cycle, order);
        var active = store.db.queryForList(
                "select i.issue_id from expert_service_issue i join expert_service_issue_node n on n.issue_id=i.issue_id where i.order_id=? and i.member_id=? and n.node_code=? and i.kind in ('DELAY','WITHDRAWAL') and i.issue_status in ('PENDING','CONTACTED','PAUSED','AWAITING_ADJUSTMENT')",
                String.class, order, member, node);
        if (!active.isEmpty()) {
            store.db.update(
                    "insert into expert_service_issue_event(issue_id,event_type,note,operator_name,event_time) values(?,?,?,'系统',?)",
                    active.getFirst(), kind, note, store.now());
            return;
        }
        var id = UUID.randomUUID().toString();
        store.db.update(
                "insert into expert_service_issue(issue_id,order_id,member_id,applicant_id,applicant_name,kind,node_code,issue_status,reason,created_time) values(?,?,?,?,?,?,?,'PENDING',?,?)",
                id, order, member, user, "责任专家 " + user, kind, node, note, store.now());
        store.db.update("insert into expert_service_issue_node values(?,?)", id, node);
        store.notifyBusiness(order, id, "执行异常待核实", note);
    }
}
