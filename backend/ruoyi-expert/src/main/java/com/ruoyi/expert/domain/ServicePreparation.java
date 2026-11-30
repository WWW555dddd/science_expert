package com.ruoyi.expert.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.util.StdConverter;

public final class ServicePreparation {
    private ServicePreparation() {
    }

    /** HTTP integer fields reject fractional values instead of coercing them to a cheaper workload. */
    public static final class WholeNumber extends StdConverter<BigDecimal, Integer> {
        @Override
        public Integer convert(BigDecimal value) {
            return value.intValueExact();
        }
    }

    public record Demand(String serviceType, String serviceScope, String serviceLocation, String region,
            LocalDateTime expectedStart, LocalDateTime expectedEnd,
            @JsonDeserialize(converter = WholeNumber.class) Integer expertCount,
            @JsonDeserialize(converter = WholeNumber.class) Integer personDays,
            String deliverables, BigDecimal requestedBudget, String budgetReason,
            List<Location> locations, List<Workload> workloads, java.util.Map<String,String> labels) {
        public Demand(String serviceType, String serviceScope, String serviceLocation, String region,
                LocalDateTime expectedStart, LocalDateTime expectedEnd, Integer expertCount, Integer personDays,
                String deliverables, BigDecimal requestedBudget, String budgetReason) {
            this(serviceType, serviceScope, serviceLocation, region, expectedStart, expectedEnd, expertCount,
                    personDays, deliverables, requestedBudget, budgetReason, List.of(), List.of(), java.util.Map.of());
        }
    }

    public record Location(String level, List<String> areaPath, String address, BigDecimal longitude,
            BigDecimal latitude, String coordinateSystem) {
    }

    public record Workload(String grade, String unit,
            @JsonDeserialize(converter = WholeNumber.class) Integer people,
            @JsonDeserialize(converter = WholeNumber.class) Integer quantity) {
    }

    public record Source(String sourceSystem, String sourceRef, String auditFact, Long customerId,
            Long businessOperatorId, String previewRef, String requestId, Demand demand) {
    }

    public record Intake(Integer version, String decision, String note, Long firstFinanceId) {
    }

    public record Staff(int version, Long firstFinanceId, Long secondFinanceId, Long reportId, Long creditId,
            String reason) {
    }

    public record ReturnDemand(int version, int budgetRound, int revision, String reason) {
    }

    public record Resubmission(Integer version, Demand demand, List<String> retainedFileIds) {
        public Resubmission(Integer version, Demand demand) {
            this(version, demand, null);
        }
    }

    public record Attachment(String fileId, String fileName, String contentHash, long fileSize,
            int uploadedVersion) {
    }

    public record InvitationReply(int version, boolean accepted, String note) {
    }

    public record InvitationCancel(int version, String note) {
    }

    public record Budget(BigDecimal amount, String reason, Arrangement arrangement, Integer revision) {
        public Budget(BigDecimal amount, String reason) {
            this(amount, reason, null, null);
        }
    }

    public record BudgetRevision(int demandVersion, int budgetRound, String state, BigDecimal amount,
            String reason) {
    }

    public record Review(int round, Boolean approved, String note, BigDecimal amount) {
    }

    public record Expert(Long userId, String responsibility, LocalDateTime acceptedAt, String source,
            String evidence,
            @JsonDeserialize(converter = WholeNumber.class) Integer workDays, String billingUnit) {
        public Expert(Long userId, String responsibility, LocalDateTime acceptedAt, String source,
                String evidence, Integer workDays) {
            this(userId, responsibility, acceptedAt, source, evidence, workDays, "DAY");
        }
        public Expert {
            if (billingUnit == null) billingUnit = "DAY";
        }
    }

    public record Draft(int revision, Arrangement arrangement) {
    }

    public record Arrangement(String serviceType, String serviceScope, String serviceLocation,
            LocalDateTime plannedStart,
            LocalDateTime plannedEnd, List<Expert> experts, List<ServiceTaskRequests.Node> nodes, String region) {
    }
}
