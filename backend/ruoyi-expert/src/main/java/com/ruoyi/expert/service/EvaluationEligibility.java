package com.ruoyi.expert.service;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.mapper.ServiceFeedbackMapper;

/** Read-only eligibility and completion facts shared by evaluation, notifications and archiving. */
@Service
class EvaluationEligibility {
    private static final Set<String> EXPERT = Set.of("LEAD_EXPERT", "COLLABORATOR");
    private static final Set<String> EFFECTIVE = Set.of("APPROVED", "APPEALED", "UPHELD");
    private final WorkflowStore store;
    private final ServiceFeedbackMapper mapper;

    EvaluationEligibility(WorkflowStore store, ServiceFeedbackMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    List<String> contributors(ServiceTask task) {
        if (store == null)
            return List.of();
        return store.db.queryForList(
                "select expert_id from expert_service_report_contributor where file_id=(select report_version from expert_service_report_event where order_id=? and report_status='APPROVED' order by sequence_id desc limit 1)",
                String.class, task.getOrderId());
    }

    List<Long> contributorMembers(ServiceTask task) {
        return store.db.queryForList(
                """
                select distinct m.member_id from expert_service_report_contribution c join expert_service_member m
                  on m.order_id=c.order_id and m.expert_id=c.expert_id and (c.member_id is null or c.member_id=m.member_id)
                where c.order_id=? and c.version_key=(select report_version from expert_service_report_event
                  where order_id=? and report_status='APPROVED' order by sequence_id desc limit 1)
                """,
                Long.class, task.getOrderId(), task.getOrderId());
    }

    public boolean actualService(ServiceTask task, ServiceTaskMember member) {
        return ServiceAppointmentFacts.worked(store, task, member) || store != null && store.exists(
                """
                select count(*) from expert_service_claim_member m join expert_service_expense c on c.claim_id=m.claim_id
                where m.member_id=? and c.approved>0 and c.status in ('APPROVED','PAYABLE','PART_PAID','PAID','DISPUTED','RECONCILED')
                """,
                member.getMemberId());
    }

    String noServiceReason(ServiceTask task, ServiceTaskMember member) {
        var reasons = store.db.queryForList(
                "select evaluation_reason from expert_service_member where member_id=? and registered_by is not null",
                String.class, member.getMemberId());
        if (!reasons.isEmpty())
            return reasons.getFirst();
        boolean ended = !"ACTIVE".equals(member.getMemberStatus()) || store.terminated(task.getOrderId());
        if (ended && member.getConfirmedTime() == null && !actualService(task, member)
                && !contributorMembers(task).contains(member.getMemberId())
                && !store.exists(
                        "select count(*) from expert_service_expense c join expert_service_claim_member m on m.claim_id=c.claim_id where m.member_id=? and c.waiver=false and c.status<>'REJECTED'",
                        member.getMemberId()))
            return "本次任职在启动前结束，未产生履约、报告贡献或费用记录";
        return null;
    }

    public boolean requiredEvaluationsComplete(ServiceTask task) {
        var rows = mapper.ratings(task.getOrderId());
        if (rows.stream().anyMatch(r -> Set.of("PENDING", "APPEALED").contains(r.status())))
            return false;
        if (store == null)
            return false;
        var contributors = contributorMembers(task);
        for (var m : task.getMembers()) {
            if (!EXPERT.contains(m.getResponsibility()))
                continue;
            boolean evaluated = rows.stream().anyMatch(r -> m.getMemberId().equals(r.memberId())
                    && "BUSINESS".equals(r.duty()) && EFFECTIVE.contains(r.status()));
            if (!evaluated && (actualService(task, m) || contributors.contains(m.getMemberId())
                    || noServiceReason(task, m) == null))
                return false;
            if (contributors.contains(m.getMemberId())
                    && rows.stream().noneMatch(r -> m.getExpertId().equals(r.expertId())
                            && "REPORT_REVIEWER".equals(r.duty()) && EFFECTIVE.contains(r.status())))
                return false;
        }
        return true;
    }

}
