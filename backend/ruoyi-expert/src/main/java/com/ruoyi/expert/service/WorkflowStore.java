package com.ruoyi.expert.service;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import com.ruoyi.common.exception.ServiceException;

@Component
public class WorkflowStore {
    final JdbcTemplate db;
    final Clock clock;
    @Autowired
    @org.springframework.context.annotation.Lazy
    WorkflowNotificationService notifications;

    @Autowired
    public WorkflowStore(JdbcTemplate db, Optional<Clock> clock) {
        this.db = db;
        this.clock = clock.orElseGet(() -> Clock.system(java.time.ZoneId.of("Asia/Shanghai")));
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    boolean exists(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args) > 0;
    }

    boolean terminated(String order) {
        return exists("select count(*) from expert_service_termination where order_id=?", order);
    }

    boolean batchAccess(String order, long user) {
        return exists(
                "select count(*) from expert_service_member where order_id=? and user_id=? and member_status not in ('ACTIVE','AWAIT_SIGNATURE') and responsibility in ('LEAD_EXPERT','COLLABORATOR')",
                order, user);
    }

    List<String> pausedNodes(String order) {
        return db.queryForList(
                """
            select distinct n.node_code from expert_service_issue i join expert_service_issue_node n on n.issue_id=i.issue_id
            where i.order_id=? and (i.issue_status in ('PAUSED','RESUME_PENDING','REPLACING') or
              (i.issue_status in ('REPLACING','CONTACTED') and exists (select 1 from expert_service_issue_event e
                where e.issue_id=i.issue_id and e.event_type='PAUSE' and not exists(select 1 from expert_service_issue_event r
                where r.issue_id=i.issue_id and r.event_id>e.event_id and r.event_type in ('RESUMED','CONTINUE')))))
            """,
                String.class, order);
    }

    List<Long> replacingExperts(String order) {
        return db.queryForList(
                """
            select distinct c.original_user_id from expert_service_coordination c
            where c.order_id=? and (c.case_status in ('REQUESTED','INVITED','PROPOSED','CONFIRMING','STALE','CANCEL_PENDING')
              or exists(select 1 from expert_service_issue i where i.case_id=c.case_id and i.issue_status='REPLACING'))
            """,
                Long.class, order);
    }

    public void guardNode(String order, String node, boolean material) {
        if (exists(
                "select count(*) from expert_service_coordination c join expert_service_node n on n.order_id=c.order_id and n.responsible_user_id=c.original_user_id where c.order_id=? and n.node_code=? and n.node_status not in ('COMPLETED','CANCELLED') and c.case_status='CONFIRMING'",
                order, node))
            throw new ServiceException("接续确认结果待回执，相关节点暂时冻结");
        if (!material && pausedNodes(order).contains(node))
            throw new ServiceException("节点暂停中，可补交材料");
    }

    void activity(String order, String node) {
        var members = db.queryForList(
                "select min(m.member_id) from expert_service_member m join expert_service_node n on m.order_id=n.order_id and m.user_id=n.responsible_user_id where m.order_id=? and n.node_code=? and m.member_status='ACTIVE' and m.responsibility in ('LEAD_EXPERT','COLLABORATOR')",
                Long.class, order, node);
        var assigned = db.queryForList(
                "select h.member_id from expert_service_node_handoff h join expert_service_member m on h.member_id=m.member_id join expert_service_node n on n.order_id=h.order_id and n.node_code=h.node_code and n.responsible_user_id=m.user_id where h.order_id=? and h.node_code=? and m.member_status='ACTIVE' order by h.accepted_time desc,h.case_id desc limit 1",
                Long.class, order, node);
        if (!assigned.isEmpty())
            members = assigned;
        if (!members.isEmpty() && members.getFirst() != null && db.update(
                "update expert_service_member_activity set activity_time=? where order_id=? and node_code=? and member_id=?",
                now(), order, node, members.getFirst()) == 0)
            db.update("insert into expert_service_member_activity values(?,?,?,?)", order, node, members.getFirst(),
                    now());
        db.update("update expert_service_node set activity_time=? where order_id=? and node_code=?", now(), order, node);
    }

    boolean unsettled(String order) {
        return exists(
                """
            select count(*) from expert_service_member m where m.order_id=? and m.responsibility in ('LEAD_EXPERT','COLLABORATOR')
            and not exists(select 1 from expert_service_member d where d.order_id=m.order_id and d.user_id=m.user_id
              and d.division_version=m.division_version and d.responsibility in ('LEAD_EXPERT','COLLABORATOR') and d.member_id<m.member_id)
            and not exists(select 1 from expert_service_claim_member l join expert_service_expense c on c.claim_id=l.claim_id
              where l.member_id=m.member_id and c.status in ('WAIVED','RECONCILED'))
            """,
                order);
    }

    void finishIssue(String id) {
        db.update("""
                update expert_service_notice set state='CLOSED',closed_time=?,closed_reason='原事项已办理'
                where subject_type='ORDER' and record_id=? and notice_kind='ACTION' and state='OPEN'
                """, now(), id);
    }

    void notify(String order, String issue, long user, String title, String note, String section) {
        if (notifications != null) {
            // Actionable reminders are projected from current state; only outcomes belong here.
            if (title.contains("决定") || title.contains("退回") || title.contains("已确认") || title.contains("终止")
                    || title.contains("生效")) {
                String round = String.valueOf(db.queryForObject(
                        "select count(*) from expert_service_timeline where order_id=?", Long.class, order));
                String key = UUID.nameUUIDFromBytes((String.valueOf(issue) + title + note + round)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
                notifications.result(order, key, user, title, note, section, issue);
            }
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override
                            public void beforeCommit(boolean readOnly) {
                                if (!readOnly)
                                    notifications.syncOrder(order);
                            }
                        });
        }
    }

    List<Long> activeDuty(String order, String duty) {
        return db.queryForList(
                """
                select distinct m.user_id from expert_service_member m
                left join expert_service_preparation p on p.order_id=m.order_id
                left join expert_service_preparation_staff s on s.preparation_id=p.preparation_id
                where m.order_id=? and m.responsibility=? and m.member_status='ACTIVE'
                  and (p.preparation_id is null or m.responsibility not in ('FINANCE_REVIEWER','REPORT_REVIEWER','CREDIT_MANAGER')
                    or ((m.responsibility='FINANCE_REVIEWER' and m.user_id in (s.first_finance_id,s.second_finance_id))
                        or (m.responsibility='REPORT_REVIEWER' and m.user_id=s.report_id)
                        or (m.responsibility='CREDIT_MANAGER' and m.user_id=s.credit_id)))
                """,
                Long.class, order, duty);
    }

    List<Long> expenseReviewers(String order, boolean finalReview) {
        var assigned = new HashSet<>(activeDuty(order, "FINANCE_REVIEWER"));
        return db.queryForList("""
                select distinct u.user_id from sys_user u
                join expert_service_order o on o.organization_id=u.dept_id
                join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id
                join sys_role_menu rm on rm.role_id=r.role_id join sys_menu m on m.menu_id=rm.menu_id
                where o.order_id=? and u.status='0' and u.del_flag='0' and r.status='0' and r.del_flag='0'
                  and m.status='0' and m.perms=?
                """, Long.class, order, finalReview ? "expert:service:expense:final" : "expert:service:expense:first")
                .stream().filter(assigned::contains).toList();
    }

    void notifyDuty(String order, String record, String duty, String title, String note, String section,
            Set<Long> excluded) {
        activeDuty(order, duty)
                .stream().filter(user -> !excluded.contains(user))
                .forEach(user -> notify(order, record, user, title, note, section));
    }

    void notifyBusiness(String order, String issue, String title, String note) {
        db.queryForList(
                "select distinct user_id from expert_service_member where order_id=? and member_status='ACTIVE' and responsibility='BUSINESS'",
                Long.class, order)
                .forEach(user -> notify(order, issue, user, title, note, "coordination"));
    }
}
