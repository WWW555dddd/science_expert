package com.ruoyi.expert.service;

import java.util.List;
import java.util.Objects;
import com.ruoyi.expert.domain.ServiceCoordination.*;
import com.ruoyi.expert.integration.ServiceCollaborationPort;
import com.ruoyi.expert.integration.ServiceArrangementChangePort;

/** The accepted invitation is the local arrangement source. All calls hold the order lock. */
final class LocalServiceArrangement implements ServiceCollaborationPort, ServiceArrangementChangePort {
    private final WorkflowStore store;

    LocalServiceArrangement(WorkflowStore store) {
        this.store = store;
    }

    public Proposal request(ReplacementRequest request) {
        List<Proposal> plans = store.db.query("""
            select invitation_id,user_id,expert_id from expert_service_replacement_invitation
            where order_id=? and request_id=? and reply_status='ACCEPTED' and cancelled_at is null
            """,
                (r, n) -> new Proposal("PLAN-" + r.getString(1), "DIV-" + r.getString(1), r.getLong(2),
                        r.getString(3)),
                request.orderId(), request.requestId());
        return plans.isEmpty() ? null : plans.getFirst();
    }

    public Confirmation confirm(ReplacementRequest request, Proposal proposal) {
        if (!Objects.equals(request(request), proposal))
            return receipt(request, proposal, "REJECTED");
        store.db.update(
                "update expert_service_replacement_invitation set effective_at=coalesce(effective_at,?) where request_id=?",
                store.now(), request.requestId());
        return receipt(request, proposal, "CONFIRMED");
    }

    public Confirmation query(ReplacementRequest request, Proposal proposal) {
        boolean effective = store.exists(
                "select count(*) from expert_service_replacement_invitation where request_id=? and effective_at is not null",
                request.requestId());
        return receipt(request, proposal,
                effective && Objects.equals(request(request), proposal) ? "CONFIRMED" : "NOT_FOUND");
    }

    private Confirmation receipt(ReplacementRequest request, Proposal proposal, String status) {
        return new Confirmation(request.requestId(), proposal.planId(), proposal.divisionVersion(), status);
    }

    public boolean cancel(ReplacementRequest request) {
        if (store.exists(
                "select count(*) from expert_service_replacement_invitation where request_id=? and effective_at is not null",
                request.requestId()))
            return false;
        store.db.update(
                """
            update expert_service_replacement_invitation set cancelled_at=?,reply_status=case when reply_status='PENDING' then 'CANCELLED' else reply_status end
            where request_id=? and cancelled_at is null and reply_status in ('PENDING','ACCEPTED')
            """,
                store.now(), request.requestId());
        return true;
    }

    public Receipt request(Request request) {
        return new Receipt("CHANGE-" + request.requestId(), request.requestId(), request.orderId(),
                request.organizationId(),
                request.divisionVersion(), "DIV-" + request.requestId(), request.nodeCode(), request.requestedEnd(),
                null);
    }
}
