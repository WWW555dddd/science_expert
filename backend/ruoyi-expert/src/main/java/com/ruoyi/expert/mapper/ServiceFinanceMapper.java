package com.ruoyi.expert.mapper;

import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.expert.domain.ServiceFinance.*;

public interface ServiceFinanceMapper {
    String lockOrder(@Param("orderId") String orderId);

    List<Budget> budgets(@Param("orderId") String orderId);

    int insertBudget(@Param("id") String id, @Param("orderId") String orderId, @Param("input") BudgetInput input,
            @Param("user") Long user, @Param("role") String role);

    int insertAdjustmentBasis(@Param("id") String id, @Param("quoteId") String quoteId,
            @Param("previous") BigDecimal previous, @Param("difference") BigDecimal difference);

    int reviewBudget(@Param("id") String id, @Param("status") String status, @Param("input") Decision input,
            @Param("user") Long user);

    int setBudget(@Param("orderId") String orderId, @Param("amount") BigDecimal amount);

    List<Claim> claims(@Param("orderId") String orderId, @Param("user") Long user);

    List<Receipt> receipts(@Param("orderId") String orderId, @Param("user") Long user);

    List<ExpenseLine> expenseLines(@Param("orderId") String orderId, @Param("user") Long user,
            @Param("claimId") String claimId);
    List<ExpenseReview> reviews(@Param("orderId") String orderId, @Param("user") Long user);
    List<CheckedItem> checkedItems(@Param("orderId") String orderId, @Param("user") Long user);
    int addLine(@Param("id") String id, @Param("index") int index, @Param("item") Item item);
    int addReview(@Param("id") String id, @Param("stage") String stage, @Param("user") Long user,
            @Param("decision") String decision, @Param("amount") BigDecimal amount, @Param("note") String note,
            @Param("expected") java.time.LocalDateTime expected);
    int addLineReview(@Param("id") String id, @Param("stage") String stage, @Param("line") ItemCheck line);

    int linkClaim(@Param("id") String id, @Param("member") Long member, @Param("kind") String kind);

    int insertClaim(@Param("orderId") String orderId, @Param("id") String id,
            @Param("user") Long user, @Param("beneficiary") Long beneficiary, @Param("input") ClaimInput input,
            @Param("version") String version, @Param("total") BigDecimal total, @Param("items") String items);

    int closePendingWaiver(@Param("id") String id, @Param("status") String status,
            @Param("amount") BigDecimal amount);

    int reviewClaim(@Param("id") String id, @Param("status") String status,
            @Param("amount") BigDecimal amount, @Param("user") Long user,
            @Param("finalReview") boolean finalReview, @Param("expectedPaymentAt") java.time.LocalDateTime expectedPaymentAt);

    int applyReceipt(@Param("receiptNo") String receiptNo, @Param("id") String id, @Param("status") String status, @Param("amount") BigDecimal amount);

    int addEvent(@Param("id") String id, @Param("type") String type, @Param("user") Long user,
            @Param("amount") BigDecimal amount, @Param("note") String note);

    List<Event> events(@Param("orderId") String orderId, @Param("user") Long user);

    int setStatus(@Param("orderId") String orderId, @Param("status") String status);

    int timeline(@Param("orderId") String orderId, @Param("type") String type, @Param("note") String note,
            @Param("user") Long user, @Param("name") String name);
}
