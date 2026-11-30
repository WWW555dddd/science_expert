package com.ruoyi.expert.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 工单费用申报、审核及对应不可变历史。金额使用人民币元。 */
public final class ServiceFinance {
    private ServiceFinance() {
    }

    public record EstimateInput(String serviceType,
            @tools.jackson.databind.annotation.JsonDeserialize(converter = ServicePreparation.WholeNumber.class) Integer workDays,
            @tools.jackson.databind.annotation.JsonDeserialize(converter = ServicePreparation.WholeNumber.class) Integer expertCount,
            String region) {
    }

    public record Standard(String version, BigDecimal dailyRate, BigDecimal travelPerPerson) {
    }

    public record Item(String code, BigDecimal amount, String basis, Long expertId, String grade,
            String unit, Integer quantity, BigDecimal unitRate, String rateVersion) {
        public Item(String code, BigDecimal amount, String basis) {
            this(code, amount, basis, null, null, null, 0, null, null);
        }
    }

    public record Estimate(String estimateId, String standardVersion, List<Item> items, BigDecimal total,
            String serviceType, String region, int personDays, int expertCount, Map<Long, Integer> expertDays) {
        /** 以快照中按人天、按人数的合计拆分，历史预算沿用当时费率。 */
        public List<ExpertEstimate> getExpertEstimates() {
            if (items != null && items.stream().anyMatch(i -> i.expertId() != null)) {
                return items.stream().filter(i -> "SERVICE".equals(i.code()) && i.expertId() != null).map(i -> {
                    var travel = items.stream().filter(t -> "TRAVEL".equals(t.code())
                            && i.expertId().equals(t.expertId())).map(Item::amount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    int quantity = i.quantity() == null ? 0 : i.quantity();
                    return new ExpertEstimate(i.expertId(), "DAY".equals(i.unit()) ? quantity : 0,
                            i.amount(), travel, i.amount().add(travel),i.unit(),quantity);
                }).toList();
            }
            if (expertDays == null || expertDays.isEmpty() || items == null || personDays <= 0 || expertCount <= 0)
                return List.of();
            var daily = items.stream().filter(i -> "SERVICE".equals(i.code())).map(Item::amount)
                    .findFirst().orElse(BigDecimal.ZERO)
                    .divide(BigDecimal.valueOf(personDays), 2, java.math.RoundingMode.HALF_UP);
            var travel = items.stream().filter(i -> "TRAVEL".equals(i.code())).map(Item::amount)
                    .findFirst().orElse(BigDecimal.ZERO)
                    .divide(BigDecimal.valueOf(expertCount), 2, java.math.RoundingMode.HALF_UP);
            return expertDays.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> {
                var service = daily.multiply(BigDecimal.valueOf(entry.getValue()));
                return new ExpertEstimate(entry.getKey(), entry.getValue(), service, travel, service.add(travel));
            }).toList();
        }
    }

    public record ExpertEstimate(long userId, int workDays, BigDecimal service, BigDecimal travel,
            BigDecimal total, String billingUnit, int quantity) {
        public ExpertEstimate(long userId,int workDays,BigDecimal service,BigDecimal travel,BigDecimal total) {
            this(userId,workDays,service,travel,total,"DAY",workDays);
        }
    }

    public record BudgetInput(String estimateId, BigDecimal requested, String reason) {
    }

    public record ClaimInput(Long beneficiary, boolean waiver, String reason, List<Item> items,
            String fileId, String fileVersion, String contentHash, Long settlementId) {
        public ClaimInput(Long beneficiary, boolean waiver, String reason, List<Item> items, String fileId,
                String fileVersion, String contentHash) {
            this(beneficiary, waiver, reason, items, fileId, fileVersion, contentHash, null);
        }
    }

    public record ItemCheck(int index, BigDecimal amount, String evidence) {
    }

    public record Decision(Boolean approve, BigDecimal amount, String note, List<ItemCheck> itemChecks,
            LocalDateTime expectedPaymentAt) {
        public Decision(Boolean approve, BigDecimal amount, String note, List<ItemCheck> itemChecks) {
            this(approve, amount, note, itemChecks, null);
        }

        public Decision(Boolean approve, BigDecimal amount, String note) {
            this(approve, amount, note, null);
        }
    }

    public enum ReceiptKind { CREDIT, FINAL_CREDIT, FAILURE, REVERSAL }

    public record ReceiptInput(Long organizationId, String orderId, String claimId, Long beneficiary,
            String receiptNo, ReceiptKind kind, BigDecimal amount, LocalDateTime occurredAt,
            String originalReceiptNo, String note, String currency) {
    }

    public record Receipt(String claimId, String receiptNo, ReceiptKind kind, BigDecimal amount,
            LocalDateTime occurredAt, String originalReceiptNo, String note) {
    }

    public record Payable(long cursor, long organizationId, String orderId, String claimId, long beneficiary,
            BigDecimal approved, BigDecimal received, String status, LocalDateTime expectedPaymentAt,
            String currency, BigDecimal approvedServiceFee, BigDecimal approvedTravelReimbursement) {
    }

    public record Budget(String budgetId, String estimateId, String standardVersion, BigDecimal estimated,
            String estimateItems, BigDecimal requested, Long applicant, String sourceRole, String reason,
            String status,
            BigDecimal approved, Long reviewer, String reviewNote, LocalDateTime createTime,
            BigDecimal previousApproved, BigDecimal difference) {
    }

    public record Claim(String claimId, Long beneficiary, Long applicant, String standardVersion, boolean waiver,
            String reason, String items, BigDecimal submitted, BigDecimal approved, String fileId,
            String fileVersion, String contentHash, String status, Long firstReviewer, Long finalReviewer,
            String batchNo, BigDecimal receiptAmount, LocalDateTime createTime, Long settlementId,
            String settlementKind,
            String serviceFacts, String reportReference, String reportFileId, String reportFileName,
            String voucherName, LocalDateTime expectedPaymentAt) {
    }

    public record Settlement(Long settlementId, Long memberId, Long beneficiary, String beneficiaryName,
            String kind,
            String status, boolean canClaim, String serviceFacts, Integer plannedDays,
            BigDecimal plannedServiceFee) {
    }

    public record Event(String claimId, String eventType, Long operatorId, BigDecimal amount, String note,
            LocalDateTime eventTime) {
    }

    public record ExpenseLine(String claimId, int index, String code, BigDecimal amount, String basis) {}

    public record ExpenseReview(String claimId, String stage, Long reviewer, String decision,
            BigDecimal amount, String note, LocalDateTime expectedPaymentAt, LocalDateTime reviewedAt) {}

    public record CheckedItem(String claimId, String stage, int index, BigDecimal amount, String evidence) {
    }

    public record Details(BigDecimal approvedBudget, List<Budget> budgets, List<Claim> claims, List<Event> events,
            boolean canDelegate, List<Settlement> settlements, List<Receipt> receipts,
            List<CheckedItem> checkedItems, List<ExpenseLine> expenseLines, List<ExpenseReview> reviews,
            Estimate initialEstimate, Estimate dispatchEstimate, BigDecimal initialRequested,
            BigDecimal initialApproved,
            boolean canReviewBudget, boolean pendingAdjustment, String claimStandardVersion,
            List<String> awaitingReviewer,
            boolean canPrecheck, boolean canFinalReview) {
    }
}
