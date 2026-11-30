package com.ruoyi.expert.domain;

import java.time.LocalDateTime;
import java.util.List;

public final class ServiceWorkflow {
    private ServiceWorkflow() {
    }

    public record Application(String kind, String nodeCode, String reason, LocalDateTime requestedEnd,
            String completedWork, String remainingWork, String requestId) {
    }

    public record Reply(String note) {
    }

    public record NodeDeadline(LocalDateTime plannedEnd, String note, Boolean formalChange) {
        public NodeDeadline {
            formalChange = Boolean.TRUE.equals(formalChange);
        }
    }

    public record Contact(String channel, LocalDateTime contactedAt, String result, LocalDateTime replyDeadline,
            Boolean requiresReply, String awaitedItem) {
        public Contact {
            requiresReply = Boolean.TRUE.equals(requiresReply);
        }
    }

    public record Decision(String action, String note, LocalDateTime plannedEnd, String completedWork,
            String remainingWork, String materialDisposition, Boolean formalChange) {
        public Decision {
            formalChange = Boolean.TRUE.equals(formalChange);
        }

        public Decision(String action, String note, LocalDateTime plannedEnd, String completedWork,
                String remainingWork, String materialDisposition) {
            this(action, note, plannedEnd, completedWork, remainingWork, materialDisposition, false);
        }
    }

    public record Event(String eventType, String note, String operatorName, LocalDateTime eventTime,
            String channel, LocalDateTime replyDeadline, long eventId) {
    }

    public record Issue(String issueId, String kind, String nodeCode, long applicantId, String applicantName,
            String status, String reason, LocalDateTime requestedEnd, String completedWork, String remainingWork,
            String caseId, LocalDateTime createdTime, List<Event> events, List<String> allowedActions,
            List<String> nodeCodes, String contactPhone, String caseStatus, String arrangementRequestId) {
    }

    public record Stage(String key, String title, String status, String nextActor, String description,
            String section, boolean actionable) {
    }

    public record Todo(String todoId, String orderId, String workOrderNo, String title, String description,
            LocalDateTime createdTime, boolean read, boolean done, String section) {
    }
}
