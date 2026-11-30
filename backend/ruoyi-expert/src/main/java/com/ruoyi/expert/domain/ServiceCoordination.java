package com.ruoyi.expert.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 工单异常核实、正式接续方案及外部报告事件。 */
public final class ServiceCoordination {
    private ServiceCoordination() {
    }

    public record Evidence(String nodeCode, String reason, String contact, String facts,
            String completedWork, String remainingWork) {
    }

    public record Continuation(String decision, LocalDateTime plannedEnd, String continuedServiceFact) {
        public Continuation(String decision, LocalDateTime plannedEnd) {
            this(decision, plannedEnd, null);
        }
    }

    public record Successor(Long userId) {
    }

    public record InvitationDecision(Boolean accepted, String note) {
    }

    public record ArrangementEvent(String eventId, String requestId, String type, Proposal proposal,
            Confirmation confirmation) {
    }

    public record Handoff(String note, String planId, String divisionVersion) {
    }

    public record CaseRecord(String caseId, String nodeCode, Long originalUserId, String reason,
            String contact, String facts, String completedWork, String remainingWork,
            String status, String decision, String planId, String divisionVersion, Long successorUserId,
            String successorExpertId, Integer attempts, String deliveryNote, Long verifiedBy,
            LocalDateTime createdTime, LocalDateTime revisedEnd) {
    }

    public record NodeWork(String nodeCode, Long responsibleUserId, int progressPercent,
            LocalDateTime plannedEnd, Integer version) {
    }

    public record Material(String nodeCode, String fileId, String fileVersion, String contentHash) {
    }

    public record DivisionMember(Long userId, String expertId, String responsibility, String divisionVersion) {
    }

    public record ReplacementRequest(String requestId, String orderId, String taskId,
            Long organizationId, String dispatchId, String scheduleId, String divisionVersion,
            Long originalUserId, String originalExpertId, String responsibility, Long decisionBy,
            Evidence evidence, LocalDateTime plannedEnd, BigDecimal approvedBudget,
            List<NodeWork> nodes, List<Material> materials, List<DivisionMember> members) {
    }

    public record Proposal(String planId, String divisionVersion, Long successorUserId,
            String successorExpertId) {
    }

    public record Confirmation(String requestId, String planId, String divisionVersion, String status) {
    }

    public record ReportEvent(String eventId, String reportId, String reportVersion, String status,
            String source, LocalDateTime occurredAt, List<String> contributors, String reason, String artifactRef) {
        public ReportEvent(String eventId, String reportId, String reportVersion, String status) {
            this(eventId, reportId, reportVersion, status, null, null, null, null, null);
        }
    }

    public record ReportRecord(String eventId, String reportId, String reportVersion, String status,
            String source, LocalDateTime receivedTime) {
    }

    public record Reminder(String nodeCode, String nodeName, String reason, LocalDateTime deadline) {
    }

    public record Overview(List<Reminder> reminders, List<CaseRecord> cases, List<ReportRecord> reports) {
    }
}
