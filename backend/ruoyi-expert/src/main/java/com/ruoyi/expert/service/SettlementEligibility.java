package com.ruoyi.expert.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import com.ruoyi.expert.domain.ServiceFinance.*;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.mapper.ServiceFinanceMapper;

/** Shared appointment-level settlement decisions used by the work order and expense screens. */
@Service
class SettlementEligibility {
    private static final Set<String> EXPERT = Set.of("COLLABORATOR", "LEAD_EXPERT");
    private static final Set<String> CLOSED = Set.of("WAIVED", "RECONCILED");
    private final ServiceFinanceMapper mapper;
    private final ServiceOperator operator;
    private final WorkflowStore store;

    SettlementEligibility(ServiceFinanceMapper mapper, ServiceOperator operator, WorkflowStore store) {
        this.mapper = mapper;
        this.operator = operator;
        this.store = store;
    }

    public List<Settlement> availableClaimBatches(ServiceTask task) {
        return batches(task, mapper.claims(task.getOrderId(), null), false).stream().filter(Settlement::canClaim)
                .toList();
    }

    List<Settlement> batches(ServiceTask task, List<Claim> history) {
        return batches(task, history, true);
    }

    List<Settlement> batches(ServiceTask task, List<Claim> history, boolean filterOperator) {
        return batches(task, history, filterOperator, null);
    }

    List<Settlement> batches(ServiceTask task, List<Claim> history, boolean filterOperator,
            Estimate dispatch) {
        var result = new ArrayList<Settlement>();
        var planned = new java.util.HashMap<Long, ExpertEstimate>();
        if (dispatch != null)
            dispatch.getExpertEstimates().forEach(e -> planned.put(e.userId(), e));

        for (var m : task.getMembers()) {
            if (!EXPERT.contains(m.getResponsibility()))
                continue;
            var latest = history.stream().filter(
                    c -> Objects.equals(c.settlementId(), m.getMemberId()) && !"SUPERSEDED".equals(c.status()))
                    .reduce((a, b) -> b).orElse(null);
            String kind = !"ACTIVE".equals(m.getMemberStatus()) ? "HANDOFF"
                    : Set.of("TERMINATED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus())
                            ? "TERMINATION"
                            : "NORMAL";
            String status = latest == null ? "NOT_APPLIED"
                    : pendingWaiver(latest) ? "WAIVER_CONFIRMATION" : latest.status();
            boolean eligible = !"NORMAL".equals(kind)
                    || (completed(task, m.getMemberId()) && task.isReportReady());
            String facts = "分工版本 " + m.getDivisionVersion() + "，职责 "
                    + ("LEAD_EXPERT".equals(m.getResponsibility()) ? "牵头专家" : "协作专家");
            if (store != null) {
                if ("HANDOFF".equals(kind)) {
                    var handoffs = store.db.queryForList(
                            """
                    select c.completed_work from expert_service_coordination c
                    where c.order_id=? and c.original_user_id=? and c.case_status='HANDED_OVER'
                      and length(trim(c.completed_work))>0 and (
                        exists(select 1 from expert_service_handoff_origin h where h.case_id=c.case_id and h.member_id=?)
                        or exists(select 1 from expert_service_issue i where i.case_id=c.case_id and i.member_id=?)
                        or (not exists(select 1 from expert_service_handoff_origin h where h.case_id=c.case_id)
                            and not exists(select 1 from expert_service_issue i where i.case_id=c.case_id)
                            and c.created_time>=? and not exists(select 1 from expert_service_member newer
                              where newer.order_id=c.order_id and newer.user_id=c.original_user_id
                                and newer.responsibility=? and newer.joined_time>? and newer.joined_time<=c.created_time)))
                    order by c.created_time desc limit 1
                    """,
                            String.class, task.getOrderId(), m.getUserId(), m.getMemberId(), m.getMemberId(),
                            m.getJoinedTime(), m.getResponsibility(), m.getJoinedTime());
                    eligible = !handoffs.isEmpty();
                    if (eligible)
                        facts += "，交接确认已完成：" + handoffs.getFirst();
                }
                if ("TERMINATION".equals(kind))
                    eligible = store.exists(
                            "select count(*) from expert_service_termination where order_id=? and length(trim(material_disposition))>0",
                            task.getOrderId());
                var notes = store.db.queryForList(
                        "select completed_work from expert_service_issue where order_id=? and member_id=? and completed_work is not null order by created_time desc limit 1",
                        String.class, task.getOrderId(), m.getMemberId());
                if (!notes.isEmpty())
                    facts += "，已完成：" + notes.getFirst();
            }
            boolean legacyWaiver = "WAIVER_CONFIRMATION".equals(status);
            boolean claim = eligible && (legacyWaiver || Set.of("NOT_APPLIED", "REJECTED").contains(status))
                    && (!filterOperator || operator.userId().equals(m.getUserId())
                            || !legacyWaiver && canDelegate(task))
                    && !Set.of("ARCHIVED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus());
            var workflow = store;
            String expertName = workflow != null && workflow.notifications != null
                    ? workflow.notifications.account(m.getUserId())
                    : "专家账号 " + m.getUserId();
            Integer days = null;
            BigDecimal fee = null;
            // The dispatch quote predates any reassignment and cannot price the replacement appointment.
            if (planned.containsKey(m.getUserId()) && "NORMAL".equals(kind)
                    && task.getMembers().stream()
                            .noneMatch(other -> EXPERT.contains(other.getResponsibility())
                                    && m.getUserId().equals(other.getUserId())
                                    && other.getMemberId() < m.getMemberId())) {
                var row = planned.get(m.getUserId());
                days = row.workDays();
                fee = row.service();
            }
            result.add(new Settlement(m.getMemberId(), m.getMemberId(), m.getUserId(), expertName, kind, status,
                    claim, facts, days, fee));
        }
        return result;
    }

    public boolean settlementsClosed(ServiceTask task) {
        var rows = batches(task, mapper.claims(task.getOrderId(), null), false);
        return !rows.isEmpty() && rows.stream().allMatch(row -> closed(row.status()));
    }

    static boolean closed(String status) {
        return status != null && CLOSED.contains(status);
    }

    static boolean pendingWaiver(Claim claim) {
        return claim.waiver() && Set.of("PENDING", "PRECHECKED").contains(claim.status());
    }

    boolean completed(ServiceTask task, Long memberId) {
        var member = task.getMembers().stream().filter(m -> Objects.equals(m.getMemberId(), memberId)).findFirst()
                .orElse(null);
        if (member == null)
            return false;
        var nodes = ServiceAppointmentFacts.assigned(store, task, member);
        return nodes.isEmpty()
                ? "COMPLETED".equals(task.getExecutionStatus())
                        && ServiceAppointmentFacts.worked(store, task, member)
                : nodes.stream().allMatch(n -> "COMPLETED".equals(n.getNodeStatus()));
    }

    boolean canDelegate(ServiceTask task) {
        return task.getMembers().stream().anyMatch(m -> "BUSINESS".equals(m.getResponsibility())
                && "ACTIVE".equals(m.getMemberStatus()) && operator.userId().equals(m.getUserId()))
                && (operator.permissions().contains("*:*:*")
                        || operator.permissions().contains("expert:service:expense:delegate"));
    }

}
