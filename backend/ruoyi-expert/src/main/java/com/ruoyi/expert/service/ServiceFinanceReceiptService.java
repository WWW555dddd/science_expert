package com.ruoyi.expert.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceFinance.*;

/** The finance system owns the transfer. This inbox records the reported accounting facts. */
@Service
public class ServiceFinanceReceiptService {
    static final String SYNC = "expert:service:finance:sync";
    private final WorkflowStore store;
    private final ServiceOperator operator;
    private final ServiceFinanceService finance;

    public ServiceFinanceReceiptService(WorkflowStore store, ServiceOperator operator, ServiceFinanceService finance) {
        this.store = store;
        this.operator = operator;
        this.finance = finance;
    }

    private long organization() {
        Long org = operator.organizationId();
        if (org == null || !operator.permissions().contains(SYNC))
            throw new ServiceException("需要本机构专用财务接口账号", 403);
        return org;
    }

    @Transactional(readOnly = true)
    public List<Payable> pending(long after, int limit) {
        long org = organization();
        require(after >= 0 && limit > 0 && limit <= 200, "起始位置或查询条数无效");
        return store.db.query("""
                select c.sequence_id,o.organization_id,c.order_id,c.claim_id,c.beneficiary,c.approved,
                       coalesce(c.receipt_amount,0),c.status,c.expected_payment_at,
                       sum(case when l.code='SERVICE' then v.amount end),
                       sum(case when l.code='TRAVEL' then v.amount end),count(v.line_index)
                from expert_service_expense c join expert_service_order o on o.order_id=c.order_id
                left join expert_service_expense_line_review v on v.claim_id=c.claim_id and v.review_stage='FINAL'
                left join expert_service_expense_line l on l.claim_id=v.claim_id and l.line_index=v.line_index
                where o.organization_id=? and c.sequence_id>? and c.waiver=0 and c.final_reviewer is not null
                  and c.status in ('APPROVED','PAYABLE','PAID','PART_PAID','DISPUTED')
                group by c.sequence_id,o.organization_id,c.order_id,c.claim_id,c.beneficiary,c.approved,
                    c.receipt_amount,c.status,c.expected_payment_at
                order by c.sequence_id limit ?
                """, (r, i) -> new Payable(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4), r.getLong(5),
                        r.getBigDecimal(6), r.getBigDecimal(7), r.getString(8), r.getObject(9, LocalDateTime.class), "CNY",
                        breakdown(r.getBigDecimal(10),r.getInt(12)), breakdown(r.getBigDecimal(11),r.getInt(12))),
                org, after, limit);
    }

    private static BigDecimal breakdown(BigDecimal sum, int count) {
        return count == 0 ? null : Objects.requireNonNullElse(sum, BigDecimal.ZERO);
    }

    @Transactional
    public void receive(ReceiptInput input) {
        long org = organization();
        require(input != null && Objects.equals(input.organizationId(), org), "回执机构与接口账号不符");
        validate(input, store.now());
        // All review, budget and receipt mutations take the same order lock first.
        if (store.db.queryForList("""
                select order_id from expert_service_order where organization_id=? and order_id=? for update
                """, String.class, org, input.orderId()).isEmpty())
            throw new ServiceException("工单不属于本机构", 403);
        var prior = store.db.query("""
                select organization_id,order_id,claim_id,beneficiary,receipt_no,kind,amount,occurred_at,
                       original_receipt_no,note,currency from expert_service_finance_receipt
                where organization_id=? and receipt_no=?
                """, (r, i) -> new ReceiptInput(r.getLong(1), r.getString(2), r.getString(3), r.getLong(4),
                        r.getString(5), ReceiptKind.valueOf(r.getString(6)), r.getBigDecimal(7),
                        r.getObject(8, LocalDateTime.class), r.getString(9), r.getString(10),r.getString(11)), org, input.receiptNo());
        if (!prior.isEmpty()) {
            if (!sameFact(input, prior.getFirst()))
                throw conflict();
            return;
        }
        var approved = store.db.query("""
                select approved,status from expert_service_expense where order_id=? and claim_id=?
                and beneficiary=? and waiver=0 and first_reviewer is not null and final_reviewer is not null
                and first_reviewer<>final_reviewer and approved>0
                and status in ('APPROVED','PAYABLE','PAID','PART_PAID','RECONCILED','DISPUTED')
                """, (r,i) -> new Approved(r.getBigDecimal(1), r.getString(2)),
                input.orderId(), input.claimId(), input.beneficiary());
        require(!approved.isEmpty(), "此工单、费用单及受益专家没有已复审的核定清单");
        if (input.kind() == ReceiptKind.REVERSAL)
            checkOriginal(input);
        try {
            store.db.update("""
                    insert into expert_service_finance_receipt
                    (organization_id,order_id,claim_id,beneficiary,receipt_no,kind,amount,occurred_at,
                     original_receipt_no,note,currency,received_by) values(?,?,?,?,?,?,?,?,?,?,?,?)
                    """, org, input.orderId(), input.claimId(), input.beneficiary(), input.receiptNo(),
                    input.kind().name(), input.amount(), input.occurredAt(), input.originalReceiptNo(), input.note(), input.currency(),
                    operator.userId());
        } catch (DuplicateKeyException e) {
            // Identical facts share the same order lock. A concurrent collision here belongs to another order.
            throw conflict();
        }
        BigDecimal net = store.db.queryForObject("""
                select coalesce(sum(case kind when 'REVERSAL' then -amount when 'FAILURE' then 0 else amount end),0)
                from expert_service_finance_receipt where organization_id=? and claim_id=?
                """, BigDecimal.class, org, input.claimId());
        require(net.compareTo(new BigDecimal("99999999999999.99")) <= 0, "累计到账额超出可记录范围");
        var claim = approved.getFirst();
        String status = receiptStatus(claim.amount(), net, input.kind(), claim.status());
        finance.recordReceipt(input.orderId(), input.claimId(), status, net, input);
    }

    private record Approved(BigDecimal amount, String status) {}

    static void validate(ReceiptInput r, LocalDateTime now) {
        require("CNY".equals(r.currency()), "财务接口仅接受人民币 CNY 回执");
        require(identifier(r.orderId(), 36) && identifier(r.claimId(), 36) && r.beneficiary() != null
                && identifier(r.receiptNo(), 80) && r.kind() != null, "工单、申报、专家、流水号或回执类型无效");
        require(r.amount() != null && r.amount().signum() >= 0 && (r.amount().signum() > 0 || r.kind() == ReceiptKind.FINAL_CREDIT)
                && r.amount().scale() <= 2 && r.amount().compareTo(new BigDecimal("99999999999999.99")) <= 0,
                "金额超出范围或精度无效");
        require(r.occurredAt() != null && !r.occurredAt().isAfter(now) && r.occurredAt().getNano()%1000 == 0,
                "实际到账时间不能晚于当前时间，最多保留微秒");
        require(r.note() == null || r.note().length() <= 500, "回执说明最多 500 字");
        require(r.kind() == ReceiptKind.REVERSAL ? identifier(r.originalReceiptNo(), 80)
                && !r.originalReceiptNo().equals(r.receiptNo()) : r.originalReceiptNo() == null, "冲正须引用原到账流水");
    }

    private void checkOriginal(ReceiptInput r) {
        var original = store.db.query("""
                select p.amount-coalesce((select sum(x.amount) from expert_service_finance_receipt x
                   where x.organization_id=p.organization_id and x.original_receipt_no=p.receipt_no),0)
                from expert_service_finance_receipt p where p.organization_id=? and p.order_id=? and p.claim_id=?
                and p.beneficiary=? and p.receipt_no=? and p.kind in ('CREDIT','FINAL_CREDIT') and p.occurred_at<=?
                """, (rs,i) -> rs.getBigDecimal(1), r.organizationId(), r.orderId(), r.claimId(), r.beneficiary(),
                r.originalReceiptNo(), r.occurredAt());
        require(!original.isEmpty() && original.getFirst().compareTo(r.amount()) >= 0, "原流水归属、时间或可冲正余额不匹配");
    }

    static String receiptStatus(BigDecimal approved, BigDecimal net, ReceiptKind kind, String previous) {
        if (kind == ReceiptKind.FAILURE) return previous;
        int comparison = net.compareTo(approved);
        if (comparison == 0) return "RECONCILED";
        if (comparison > 0 || kind == ReceiptKind.FINAL_CREDIT || "DISPUTED".equals(previous)) return "DISPUTED";
        return net.signum() == 0 ? "APPROVED" : "PART_PAID";
    }

    static boolean sameFact(ReceiptInput a, ReceiptInput b) {
        return a.organizationId().equals(b.organizationId()) && a.orderId().equals(b.orderId())
                && a.claimId().equals(b.claimId()) && a.beneficiary().equals(b.beneficiary())
                && a.receiptNo().equals(b.receiptNo()) && a.kind() == b.kind() && a.amount().compareTo(b.amount()) == 0
                && a.occurredAt().equals(b.occurredAt()) && Objects.equals(a.originalReceiptNo(), b.originalReceiptNo())
                && Objects.equals(a.note(), b.note()) && a.currency().equals(b.currency());
    }

    private static boolean identifier(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max && value.equals(value.strip());
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new ServiceException(message);
    }

    private static ServiceException conflict() {
        return new ServiceException("该财务流水号已登记为不同的回执事实", 409);
    }
}
