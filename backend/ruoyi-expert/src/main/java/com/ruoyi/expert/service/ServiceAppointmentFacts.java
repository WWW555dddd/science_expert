package com.ruoyi.expert.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.domain.ServiceTaskNode;

/** Resolve work to the appointment that owned it, even when one account joins again. */
final class ServiceAppointmentFacts {
    private ServiceAppointmentFacts() {
    }

    static List<ServiceTaskNode> assigned(WorkflowStore store, ServiceTask task, ServiceTaskMember member) {
        var appointments = task.getMembers().stream().filter(m -> Objects.equals(member.getUserId(), m.getUserId())
                && Set.of("COLLABORATOR", "LEAD_EXPERT").contains(m.getResponsibility())).toList();
        long initial = appointments.stream().mapToLong(ServiceTaskMember::getMemberId).min().orElseThrow();
        return task.getNodes().stream().filter(n -> member.getUserId().equals(n.getResponsibleUserId()))
                .filter(n -> {
                    if (store == null)
                        return member.getMemberId() == initial;
                    var owners = store.db.queryForList("""
                select member_id from expert_service_node_handoff where order_id=? and node_code=?
                order by accepted_time desc,case_id desc limit 1
                """, Long.class, task.getOrderId(), n.getNodeCode());
                    if (!owners.isEmpty())
                        return owners.getFirst().equals(member.getMemberId());
                    var activeOnNode = store.db.queryForList(
                            """
                select a.member_id from expert_service_member_activity a join expert_service_member m on m.member_id=a.member_id
                where a.order_id=? and a.node_code=? and m.user_id=? order by a.activity_time desc,a.member_id desc limit 1
                """,
                            Long.class, task.getOrderId(), n.getNodeCode(), member.getUserId());
                    return activeOnNode.isEmpty() ? member.getMemberId() == initial
                            : member.getMemberId().equals(activeOnNode.getFirst());
                }).toList();
    }

    static boolean worked(WorkflowStore store, ServiceTask task, ServiceTaskMember member) {
        if (assigned(store, task, member).stream().anyMatch(n -> (n.getProgressPercent() > 0
                || "COMPLETED".equals(n.getNodeStatus())) &&
                (store == null || !store.exists(
                        "select count(*) from expert_service_node_handoff where order_id=? and node_code=? and member_id=?",
                        task.getOrderId(), n.getNodeCode(), member.getMemberId()))))
            return true;
        if (store == null)
            return false;
        if (store.exists("select count(*) from expert_service_member_activity where order_id=? and member_id=?",
                task.getOrderId(), member.getMemberId()))
            return true;
        if (store.exists("select count(*) from expert_service_report_part where order_id=? and member_id=?",
                task.getOrderId(), member.getMemberId()) ||
                store.exists(
                        "select count(*) from expert_service_report_version where order_id=? and author_member_id=?",
                        task.getOrderId(), member.getMemberId()))
            return true;
        if (store.exists(
                """
            select count(*) from expert_service_handoff_origin h join expert_service_material_grant g on g.case_id=h.case_id
            join expert_service_document d on d.file_id=g.document_id and d.order_id=g.order_id
            where h.member_id=? and g.order_id=? and d.uploaded_by=? and d.uploaded_time>=?
            """,
                member.getMemberId(), task.getOrderId(), member.getUserId(), member.getJoinedTime()))
            return true;
        return store.exists(
                """
            select count(*) from expert_service_document d where d.order_id=? and d.uploaded_by=? and d.purpose='PROCESS'
            and d.uploaded_time>=? and not exists(select 1 from expert_service_member n where n.order_id=d.order_id
            and n.user_id=d.uploaded_by and n.responsibility in ('COLLABORATOR','LEAD_EXPERT') and n.member_id>?
            and n.joined_time<=d.uploaded_time)
            """,
                task.getOrderId(), member.getUserId(), member.getJoinedTime(), member.getMemberId());
    }
}
