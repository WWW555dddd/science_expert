package com.ruoyi.expert.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceFinance.*;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.integration.ServiceFilePort;
import com.ruoyi.expert.mapper.ServiceFinanceMapper;

@Service
public class ServiceFinanceService {
    private static final Set<String> EXPERT = Set.of("COLLABORATOR", "LEAD_EXPERT");
    private static final Set<String> FUNDED = Set.of("APPROVED", "PAYABLE", "PART_PAID", "PAID", "DISPUTED",
            "RECONCILED");
    private final SettlementEligibility eligibility;
    private final ServiceFinanceMapper mapper;
    @org.springframework.beans.factory.annotation.Autowired
    private WorkflowStore workflowStore;
    private final ServiceTaskService tasks;
    private final ServiceOperator operator;
    private final ServiceFilePort files;
    private final ServiceQuoteService quotes;

    public ServiceFinanceService(ServiceFinanceMapper mapper, ServiceTaskService tasks,
            ServiceOperator operator, ServiceFilePort files, ServiceQuoteService quotes, SettlementEligibility eligibility) {
        this.eligibility = eligibility;
        this.mapper = mapper;
        this.tasks = tasks;
        this.operator = operator;
        this.files = files;
        this.quotes = quotes;
    }

    @Transactional(readOnly = true)
    public Estimate estimate(EstimateInput input) {
        check(input != null && input.workDays() != null && input.workDays() >= 1 && input.workDays() <= 365
                && input.expertCount() != null && input.expertCount() >= 1 && input.expertCount() <= 100,
                "请填写有效的天数与专家人数");
        return quotes.initial(input.serviceType(), input.region(), input.expertCount(),
                input.workDays() * input.expertCount());
    }

    public record StandardInput(String version, String serviceType, BigDecimal dailyRate,
            BigDecimal travelPerPerson, java.time.LocalDateTime effectiveAt, String grade, String billingUnit) {
    }

    public java.util.List<java.util.Map<String, Object>> versions() {
        return quotes.versions();
    }

    @Transactional
    public void publishStandard(StandardInput input) {
        check(input != null && validText(input.version(), 40) && money(input.dailyRate(), true)
                && money(input.travelPerPerson(), true) && input.effectiveAt() != null, "请核对费用标准金额、版本和生效时间");
        quotes.publish(input.version(), input.serviceType(), input.grade(), input.billingUnit(), input.dailyRate(),
                input.travelPerPerson(), input.effectiveAt());
    }

    public Details details(String orderId) {
        ServiceTask task = tasks.requireSection(orderId, "finance");
        Long user = operator.userId();
        boolean full = hasRole(task, user, "BUSINESS") || hasRole(task, user, "FINANCE_REVIEWER");
        var allBudgets = mapper.budgets(orderId);
        var budgets = full ? allBudgets : List.<Budget>of();
        var claims = mapper.claims(orderId, full ? null : user);
        Long scope = full ? null : user;
        var receipts = mapper.receipts(orderId, scope);
        var checkedItems = mapper.checkedItems(orderId, scope);
        var expenseLines = mapper.expenseLines(orderId, scope, null);
        var reviews = mapper.reviews(orderId, scope);
        boolean canSeeBudget = full;
        var initial = canSeeBudget ? initialBudget(orderId) : null;
        var dispatch = quotes.dispatch(orderId);
        var reviewers = full ? workflowStore.expenseReviewers(orderId, true) : List.<Long>of();
        var awaitingReviewer = claims.stream().filter(c -> full && !c.waiver() && "PRECHECKED".equals(c.status())
                && reviewers.stream()
                        .noneMatch(r -> !r.equals(c.applicant()) && !r.equals(c.beneficiary())
                                && !r.equals(c.firstReviewer())))
                .map(Claim::claimId).toList();
        return new Details(canSeeBudget ? task.getApprovedBudget() : null, budgets, claims,
                mapper.events(orderId, full ? null : user), eligibility.canDelegate(task),
                eligibility.batches(task, mapper.claims(orderId, null), true, dispatch).stream()
                        .filter(s -> full || s.beneficiary().equals(user)).toList(),
                receipts, checkedItems, expenseLines, reviews,
                initial == null ? null : quotes.saved(initial.preparationId(), initial.round(), "INITIAL"),
                canSeeBudget ? dispatch : null,
                initial == null ? null : demandRequested(initial), initial == null ? null : initial.approved(),
                canReviewBudget(task),
                canSeeBudget && allBudgets.stream().anyMatch(b -> "PENDING".equals(b.status())),
                claimStandardVersion(orderId, allBudgets), awaitingReviewer,
                full && workflowStore.expenseReviewers(orderId, false).contains(user),
                reviewers.contains(user));
    }

    private String claimStandardVersion(String orderId, List<Budget> budgets) {
        var dispatch = quotes.dispatch(orderId);
        return dispatch != null ? dispatch.standardVersion()
                : budgets.reversed().stream()
                        .filter(b -> "APPROVED".equals(b.status())).map(Budget::standardVersion)
                        .filter(Objects::nonNull).findFirst().orElse("历史标准待核实");
    }

    private record InitialBudget(String preparationId, int round, BigDecimal approved) {
    }

    private BigDecimal demandRequested(InitialBudget initial) {
        return workflowStore.db.query("""
                select d.demand from expert_service_demand_version d
                join expert_service_demand_intake i on i.preparation_id=d.preparation_id and i.version=d.version
                where d.preparation_id=? and i.decision='APPROVE' order by d.version desc limit 1
                """, (r, i) -> JSON.parseObject(r.getString(1)), initial.preparationId())
                .stream().findFirst().map(d -> d.getBigDecimal("requestedBudget")).orElse(null);
    }

    private InitialBudget initialBudget(String orderId) {
        return workflowStore.db
                .query("""
                select p.preparation_id,b.budget_round,coalesce(f.approved_amount,b.amount)
                from expert_service_preparation p join expert_service_preparation_budget b on b.preparation_id=p.preparation_id
                left join expert_service_preparation_budget_fact f on f.preparation_id=b.preparation_id and f.budget_round=b.budget_round
                where p.order_id=? and b.decision='APPROVED' and b.budget_round > coalesce((select max(x.budget_round) from expert_service_demand_return x where x.preparation_id=p.preparation_id),0)
                order by b.budget_round limit 1
                """,
                        (r, i) -> new InitialBudget(r.getString(1), r.getInt(2), r.getBigDecimal(3)), orderId)
                .stream().findFirst().orElse(null);
    }

    @Transactional
    public String requestBudget(String orderId, BudgetInput input) {
        ServiceTask task = lock(orderId);
        String source = "TERMINATED".equals(task.getExecutionStatus()) ? "SETTLEMENT" : "BUSINESS";
        requireRole(task, "BUSINESS");
        check(input != null && validText(input.reason(), 500) && money(input.requested(), true),
                "请填写调整后的预算总额和调整原因");
        BigDecimal previous = task.getApprovedBudget();
        check(input.requested().compareTo(previous) != 0, "调整后预算总额须与当前批准额度不同");
        if ("SETTLEMENT".equals(source)) {
            BigDecimal actual = mapper.claims(orderId, null).stream().filter(c -> !"REJECTED".equals(c.status()))
                    .map(c -> FUNDED.contains(c.status()) ? c.approved() : c.submitted())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            check(actual.compareTo(task.getApprovedBudget()) > 0
                    && input.requested().compareTo(task.getApprovedBudget()) > 0
                    && input.requested().compareTo(actual) <= 0,
                    "终止后仅可依据已申报实际超额费用上调结算预算");
        }
        check(input.requested().compareTo(reserved(orderId)) >= 0, "申请额度不得低于有效核定");
        var dispatch = quotes.dispatch(orderId);
        String quoteId = dispatch == null ? null : dispatch.estimateId();
        check(input.estimateId() == null || input.estimateId().equals(quoteId), "测算依据不属于本工单的正式派单");
        check(mapper.budgets(orderId).stream().noneMatch(b -> "PENDING".equals(b.status())), "已有待审预算调整");
        String budgetId = id();
        mapper.insertBudget(budgetId, orderId, input, operator.userId(), source);
        mapper.insertAdjustmentBasis(budgetId, quoteId, previous, input.requested().subtract(previous));
        var excluded = task.getMembers().stream().filter(m -> EXPERT.contains(m.getResponsibility()))
                .map(m -> m.getUserId()).collect(java.util.stream.Collectors.toSet());
        excluded.add(operator.userId());
        workflowStore.notifyDuty(orderId, budgetId, "FINANCE_REVIEWER", "预算调整待审核", input.reason(),
                "finance", excluded);
        log(orderId, "BUDGET_REQUESTED", "已申请将批准额度从 " + previous + " 元调整为 " + input.requested() + " 元");
        return budgetId;
    }

    @Transactional
    public void reviewBudget(String orderId, String budgetId, Decision input) {
        ServiceTask task = lock(orderId);
        requireRole(task, "FINANCE_REVIEWER");
        check(canReviewBudget(task), "请由未参与本工单专家服务的独立财务审核预算调整");
        var budget = mapper.budgets(orderId).stream().filter(b -> b.budgetId().equals(budgetId))
                .findFirst().orElseThrow(() -> new ServiceException("预算调整记录不存在"));
        check("PENDING".equals(budget.status()), "预算调整已经办理");
        independent(budget.applicant());
        validateDecision(input);
        if (input.approve()) {
            if ("TERMINATED".equals(task.getExecutionStatus())) {
                BigDecimal actual = mapper.claims(orderId, null).stream()
                        .filter(c -> !"REJECTED".equals(c.status()))
                        .map(c -> FUNDED.contains(c.status()) ? c.approved() : c.submitted())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                check("SETTLEMENT".equals(budget.sourceRole()) && input.amount() != null
                        && input.amount().compareTo(task.getApprovedBudget()) > 0
                        && input.amount().compareTo(actual) <= 0, "终止后仅核准实际必要结算调整");
            }
            check(money(input.amount(), true), "请填写批准额度");
            check(input.amount().compareTo(budget.requested()) == 0 || validText(input.note(), 500),
                    "批准额度与申请金额有差异，请填写调整理由");
            check(input.amount().compareTo(task.getApprovedBudget()) != 0, "批准的调整后预算须与当前额度不同");
            check(reserved(orderId).compareTo(input.amount()) <= 0, "批准额度不能低于已核定费用");
            mapper.setBudget(orderId, input.amount());
        }
        String status = input.approve() ? "APPROVED" : "REJECTED";
        var decision = new Decision(input.approve(), input.amount(), noteOr(input.note(), "按申请金额批准预算调整"),
                input.itemChecks());
        mapper.reviewBudget(budgetId, status, decision, operator.userId());
        if (workflowStore != null)
            workflowStore.finishIssue(budgetId);
        log(orderId, "BUDGET_" + status, input.approve()
                ? "预算调整审核通过，批准额度从 " + task.getApprovedBudget() + " 元调整为 " + input.amount() + " 元"
                : "预算调整已退回");
    }

    @Transactional
    public String submit(String orderId, ClaimInput input) {
        ServiceTask task = lock(orderId);
        check(input != null && (input.reason() == null || input.reason().length() <= 500), "申报说明最多 500 字");
        String note = input.reason() == null || input.reason().isBlank() ? "无" : input.reason().strip();
        Long user = operator.userId();
        Long beneficiary = input.beneficiary() == null ? user : input.beneficiary();
        if (!user.equals(beneficiary) && !eligibility.canDelegate(task))
            throw forbidden();

        var history = mapper.claims(orderId, null);
        var candidates = eligibility.batches(task, history).stream().filter(s -> s.beneficiary().equals(beneficiary)
                && (input.settlementId() == null || input.settlementId().equals(s.settlementId())) && s.canClaim())
                .toList();
        check(candidates.size() == 1, "请选择本人可申报的唯一任职批次，或等待履约完成及报告通过");
        var batch = candidates.getFirst();
        if (input.fileId() != null)
            check(history.stream()
                    .noneMatch(c -> beneficiary.equals(c.beneficiary())
                            && (input.fileId().equals(c.fileId()) || (input.contentHash() != null
                                    && input.contentHash().equalsIgnoreCase(c.contentHash())))
                            && !"REJECTED".equals(c.status())),
                    "该凭证已用于其他费用申报");
        List<Item> items = input.items() == null ? List.of() : input.items();
        BigDecimal submitted = BigDecimal.ZERO;
        if (input.waiver()) {
            check(user.equals(beneficiary), "本次任职无费用须由受益专家本人确认");
            check(items.isEmpty() && input.fileId() == null && input.fileVersion() == null
                    && input.contentHash() == null,
                    "勾选无费用时，请勿同时提交费用项目或凭证");
        } else {
            check(!items.isEmpty() && items.size() <= 30, "请填写 1 至 30 项费用明细");
            for (Item line : items) {
                check(line != null && line.code() != null && Set.of("SERVICE", "TRAVEL").contains(line.code())
                        && validText(line.basis(), 200) && money(line.amount(), false), "费用项目、金额或依据无效");
                submitted = submitted.add(line.amount());
            }
            check(money(submitted, false), "申报总额超出可登记范围");
            boolean travel = items.stream().anyMatch(i -> "TRAVEL".equals(i.code()));
            check(!travel || validText(input.fileId(), 100), "交通差旅须上传与本次行程及金额对应的票据");
            if (input.fileId() != null || input.fileVersion() != null || input.contentHash() != null)
                verifyVoucher(task, batch, input);
        }
        String version = claimStandardVersion(orderId, mapper.budgets(orderId));
        String claimId = id();
        var saved = new ClaimInput(beneficiary, input.waiver(), note, items, input.fileId(), input.fileVersion(),
                input.contentHash(), batch.memberId());
        var oldWaiver = history.stream().filter(c -> batch.memberId().equals(c.settlementId()) && SettlementEligibility.pendingWaiver(c))
                .findFirst();
        if (oldWaiver.isPresent()) {
            Claim old = oldWaiver.get();
            check(user.equals(beneficiary), "请由专家本人核对原无费用记录");
            if (input.waiver()) {
                mapper.closePendingWaiver(old.claimId(), "WAIVED", BigDecimal.ZERO);
                event(task, old.claimId(), "WAIVED", BigDecimal.ZERO, note, "专家本人已确认本次任职无费用");
                return old.claimId();
            }
            mapper.closePendingWaiver(old.claimId(), "SUPERSEDED", null);
            mapper.addEvent(old.claimId(), "SUPERSEDED", user, null, "专家本人改为申报实际费用");
            workflowStore.finishIssue(old.claimId());
        }
        mapper.insertClaim(orderId, claimId, user, beneficiary, saved, version, submitted,
                "[]");
        saveLines(claimId, items);
        mapper.linkClaim(claimId, batch.memberId(), batch.kind());
        if (items.stream().anyMatch(i -> "SERVICE".equals(i.code())))
            recordServiceBasis(task, batch, claimId, input.fileId() != null);
        if (input.waiver()) {
            event(task, claimId, "WAIVED", BigDecimal.ZERO, note, "专家本人已确认本次任职无费用");
        } else {
            event(task, claimId, "PENDING", submitted, note,
                    user.equals(beneficiary) ? "专家已提交费用申报" : "授权经办已代专家申报费用");
        }
        return claimId;
    }

    private void verifyVoucher(ServiceTask task, Settlement batch, ClaimInput input) {
        check(validText(input.fileId(), 100) && validText(input.fileVersion(), 40)
                && input.contentHash() != null && input.contentHash().matches("[0-9a-fA-F]{64}"),
                "凭证信息不完整，请重新选择并上传文件");
        var store = workflowStore;
        String orderId = task.getOrderId();
        Long uploader = operator.userId();
        if (store != null) {
            var purposes = store.db.queryForList(
                    "select purpose from expert_service_document where order_id=? and file_id=?", String.class,
                    orderId, input.fileId());
            if (!purposes.isEmpty()) {
                check("VOUCHER".equals(purposes.getFirst()), "此文件不是费用凭证");
                if (eligibility.canDelegate(task) && store.exists(
                        "select count(*) from expert_service_document where file_id=? and uploaded_by=? and beneficiary_member_id=?",
                        input.fileId(), batch.beneficiary(), batch.memberId()))
                    uploader = batch.beneficiary();
                check(!store.exists(
                        "select count(*) from expert_service_document where file_id=? and beneficiary_member_id<>?",
                        input.fileId(), batch.memberId()), "凭证与结算批次不一致");
            }
        }
        files.verify(input.fileId(), input.fileVersion(), input.contentHash(), orderId, uploader);
    }

    private void recordServiceBasis(ServiceTask task, Settlement batch, String claimId, boolean hasVoucher) {
        var store = workflowStore;
        var member = task.getMembers().stream().filter(m -> batch.memberId().equals(m.getMemberId())).findFirst()
                .orElseThrow();
        var completedNodes = ServiceAppointmentFacts.assigned(store, task, member).stream()
                .filter(n -> "COMPLETED".equals(n.getNodeStatus())
                        || n.getProgressPercent() != null && n.getProgressPercent() > 0)
                .map(n -> n.getNodeName() + "（" + n.getNodeCode() + "，"
                        + ("COMPLETED".equals(n.getNodeStatus()) ? "已完成" : n.getProgressPercent() + "%") + "）")
                .toList();
        boolean worked = !completedNodes.isEmpty() || ServiceAppointmentFacts.worked(store, task, member);
        check(hasVoucher || worked || "HANDOFF".equals(batch.kind()), "本次任职尚无可核验的服务记录，请补交服务凭证或选择无费用");
        String facts = batch.serviceFacts();
        if (!completedNodes.isEmpty())
            facts += "。履约节点：" + String.join("、", completedNodes);
        else if (worked)
            facts += "。已核验本次任职的工作记录或过程材料";
        if ("TERMINATION".equals(batch.kind()))
            facts += store.db
                    .queryForList("select material_disposition from expert_service_termination where order_id=?",
                            String.class, task.getOrderId())
                    .stream().findFirst().map(s -> "。终止交接：" + s).orElse("");
        String[] report = tasks.reportReady(task)
                ? store.db
                        .query("""
            select e.report_id, coalesce(v.version_label,e.report_version), d.file_id from expert_service_report_event e
            left join expert_service_report_version v on v.order_id=e.order_id and v.version_key=e.report_version
            left join expert_service_document d on d.order_id=e.order_id and d.file_id=coalesce(v.file_id,e.report_version) and d.purpose='REPORT_FINAL'
            where e.order_id=? and e.report_status in ('APPROVED','ARCHIVED') order by e.sequence_id desc limit 1
            """,
                                (r, i) -> new String[] { r.getString(1) + " · 版本 " + r.getString(2),
                                        r.getString(3) },
                                task.getOrderId())
                        .stream().findFirst().orElse(null)
                : null;
        store.db.update(
                "update expert_service_expense set service_facts=?,report_reference=?,report_file_id=? where claim_id=?",
                facts, report == null ? null : report[0], report == null ? null : report[1], claimId);
    }

    @Transactional
    public void review(String orderId, String claimId, Decision input, boolean finalReview) {
        ServiceTask task = lock(orderId);
        requireRole(task, "FINANCE_REVIEWER");
        if (!workflowStore.expenseReviewers(orderId, finalReview).contains(operator.userId()))
            throw new ServiceException(finalReview ? "仅本单高级财务可复审" : "仅本单初审财务可初审", 403);
        Claim claim = find(orderId, claimId);
        check(!claim.waiver() && (finalReview ? "PRECHECKED" : "PENDING").equals(claim.status()), "当前费用状态不能办理此审核");
        independent(claim.applicant(), claim.beneficiary());
        if (finalReview) {
            check(claim.firstReviewer() != null, "缺少初审决定");
            independent(claim.firstReviewer());
        }
        validateDecision(input);
        String status = "REJECTED";
        BigDecimal approvedAmount = null;
        if (input.approve()) {
            approvedAmount = BigDecimal.ZERO;
            if ("NORMAL".equals(claim.settlementKind()) && !"TERMINATED".equals(task.getExecutionStatus())) {
                check(tasks.reportReady(task) && eligibility.completed(task, claim.settlementId()), "本人履约和正式报告尚未完成");
            }
            var rows = mapper.expenseLines(orderId, null, claimId);
            List<Item> items = rows.stream().map(l -> new Item(l.code(), l.amount(), l.basis())).toList();
            if (rows.isEmpty()) {
                items = JSON.parseArray(claim.items(), Item.class);
                saveLines(claimId, items);
            }
            var checks = input.itemChecks();
            check(checks != null && checks.size() == items.size(), "请核验每项费用依据");
            var seen = new java.util.HashSet<Integer>();
            for (var line : checks) {
                check(line != null && line.index() >= 0 && line.index() < items.size() && seen.add(line.index())
                        && validText(line.evidence(), 500) && money(line.amount(), true)
                        && line.amount().compareTo(items.get(line.index()).amount()) <= 0, "逐项核定金额或凭证意见无效");
                approvedAmount = approvedAmount.add(line.amount());
            }
            check(money(approvedAmount, false) && approvedAmount.compareTo(claim.submitted()) <= 0,
                    "核定总额须大于零且不能超过申报金额");
            if (finalReview) {
                check(reserved(orderId).add(approvedAmount).compareTo(task.getApprovedBudget()) <= 0,
                        "累计核定金额超过当前批准预算");
            }
            status = finalReview ? "APPROVED" : "PRECHECKED";
        }
        String stage = finalReview ? "FINAL" : "FIRST";
        var expected = finalReview && input.approve() ? input.expectedPaymentAt() : null;
        mapper.addReview(claimId, stage, operator.userId(), input.approve() ? "APPROVE" : "REJECT",
                approvedAmount, input.note(), expected);
        if (input.approve())
            input.itemChecks().forEach(line -> mapper.addLineReview(claimId, stage, line));
        check(mapper.reviewClaim(claimId, status, approvedAmount, operator.userId(), finalReview,
                finalReview && input.approve() ? input.expectedPaymentAt() : null) == 1, "审核状态已更新，请刷新后查看");
        String label = finalReview ? "费用复核" : "费用初审";
        String summary = label + (input.approve() ? "通过" : "退回");
        event(task, claimId, status, approvedAmount, noteOr(input.note(), "已逐项核验费用明细"), summary);
    }

    private void saveLines(String claimId, List<Item> items) {
        for (int i = 0; i < items.size(); i++)
            mapper.addLine(claimId, i, items.get(i));
    }

    void recordReceipt(String orderId, String claimId, String status, BigDecimal net, ReceiptInput input) {
        mapper.applyReceipt(input.receiptNo(), claimId, status, net);
        event(tasks.internalTask(orderId), claimId, "RECEIPT_" + input.kind(), input.amount(),
                "财务回执 " + input.receiptNo() + "，累计净到账 " + net + " 元", "财务系统已回传到账结果");
    }

    private void event(ServiceTask task, String id, String status, BigDecimal amount, String note, String summary) {
        String orderId = task.getOrderId();
        mapper.addEvent(id, status, operator.userId(), amount, note);
        var batches = eligibility.batches(task, mapper.claims(orderId, null));
        var latest = new LinkedHashMap<Long, String>();
        for (var batch : batches)
            latest.put(batch.memberId(), batch.status());
        boolean allSettled = !latest.isEmpty() && latest.values().stream().allMatch(SettlementEligibility::closed);
        String stage = "PARTIAL";
        if (allSettled)
            stage = "RECONCILED";
        else {
            for (String pending : List.of("DISPUTED", "PENDING", "PRECHECKED", "APPROVED", "PAYABLE", "PART_PAID",
                    "PAID", "WAIVER_CONFIRMATION", "REJECTED")) {
                if (latest.containsValue(pending)) {
                    stage = pending;
                    break;
                }
            }
        }
        mapper.setStatus(orderId, stage);
        if (workflowStore != null) {
            var store = workflowStore;
            store.finishIssue(id);
            Claim claim = find(orderId, id);
            var excluded = new java.util.HashSet<Long>(List.of(claim.applicant(), claim.beneficiary()));
            if ("PRECHECKED".equals(status))
                excluded.add(claim.firstReviewer());
            if ("PENDING".equals(status) || "PRECHECKED".equals(status)) {
                boolean finalReview = "PRECHECKED".equals(status);
                store.expenseReviewers(orderId, finalReview).stream().filter(u -> !excluded.contains(u))
                        .forEach(u -> store.notify(orderId, id, u, finalReview ? "高级财务待复审" : "费用待初审",
                                summary, "finance"));
            }
        }
        log(orderId, "EXPENSE_" + status, summary);
    }

    private ServiceTask lock(String orderId) {
        mapper.lockOrder(orderId);
        ServiceTask task = tasks.settlementTask(orderId);
        if (tasks.customerResultOnly(task))
            throw new ServiceException("仅工单经办、财务或相关专家可办理费用", 403);
        check(!Set.of("ARCHIVED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus()), "已归档工单不能再办理预算或费用");
        return task;
    }

    private Claim find(String orderId, String claimId) {
        return mapper.claims(orderId, null).stream().filter(c -> c.claimId().equals(claimId))
                .findFirst().orElseThrow(() -> new ServiceException("本工单没有该申报"));
    }

    private BigDecimal reserved(String orderId) {
        return mapper.claims(orderId, null).stream().filter(c -> FUNDED.contains(c.status()))
                .map(Claim::approved).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static boolean hasRole(ServiceTask task, Long user, String role) {
        return task.getMembers().stream().anyMatch(m -> Objects.equals(user, m.getUserId())
                && role.equals(m.getResponsibility()) && "ACTIVE".equals(m.getMemberStatus()));
    }

    private static boolean expert(ServiceTask task, Long user) {
        return EXPERT.stream().anyMatch(role -> hasRole(task, user, role));
    }

    private boolean canReviewBudget(ServiceTask task) {
        return hasRole(task, operator.userId(), "FINANCE_REVIEWER") && task.getMembers().stream()
                .noneMatch(m -> operator.userId().equals(m.getUserId()) && EXPERT.contains(m.getResponsibility()));
    }

    private void requireRole(ServiceTask task, String role) {
        if (!hasRole(task, operator.userId(), role))
            throw forbidden();
    }

    private void independent(Long... others) {
        for (Long other : others)
            if (operator.userId().equals(other))
                throw new ServiceException("请由独立审核人员办理", 403);
    }

    private static void validateDecision(Decision input) {
        check(input != null && input.approve() != null, "请选择审核决定");
        check(input.note() == null || input.note().length() <= 500, "审核说明最多 500 字");
        check(input.approve() || validText(input.note(), 500), "退回时请填写理由");
        check(input.approve() || input.amount() == null, "退回时不能登记批准金额");
    }

    private static String noteOr(String note, String fallback) {
        return note == null || note.isBlank() ? fallback : note.strip();
    }

    private void log(String orderId, String type, String note) {
        mapper.timeline(orderId, type, note, operator.userId(), operator.username());
    }

    private static boolean money(BigDecimal value, boolean allowZero) {
        return value != null && value.scale() <= 2 && value.compareTo(new BigDecimal("99999999999999.99")) <= 0
                && (allowZero ? value.signum() >= 0 : value.signum() > 0);
    }

    private static boolean validText(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }

    private static ServiceException forbidden() {
        return new ServiceException("当前任务职责无权办理此费用操作", 403);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new ServiceException(message);
    }
}
