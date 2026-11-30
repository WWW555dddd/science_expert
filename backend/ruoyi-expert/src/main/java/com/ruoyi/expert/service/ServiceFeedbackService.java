package com.ruoyi.expert.service;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceFeedback.*;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.mapper.ServiceFeedbackMapper;

@Service
public class ServiceFeedbackService {
    private static final Set<String> EXPERT = Set.of("LEAD_EXPERT", "COLLABORATOR");
    private static final Set<String> EFFECTIVE = Set.of("APPROVED", "APPEALED", "UPHELD");
    private static final List<Dimensions> FORMS = List.of(
            new Dimensions("CUSTOMER", "成果可用性", "响应时效", "PERF_REPORT_QUALITY", "SERVICE_RESPONSE",
                    "画像维度：历史报告质量、响应时效",
                    "例如：报告列出了需要补查的三项材料；我周二追问其中一项，专家周三给了答复。"),
            new Dimensions("BUSINESS", "规范与保密合规", "按约交付", "SERVICE_COMPLIANCE", "PERF_COMPLETION_CREDIT",
                    "画像维度：规范与保密合规、履约与信用",
                    "例如：交接时逐项核对了材料清单；报告约定周二提交，实际周四收到。"),
            new Dimensions("REPORT_REVIEWER", "报告质量", "证据分析", "PERF_REPORT_QUALITY", "TECH_EVIDENCE_COLLECTION",
                    "画像维度：历史报告质量、现场取证与证据分析",
                    "例如：报告写清了设备停机的原因；结论引用了检测记录，但缺少对应的检测日期。"),
            collaborationForm("LEAD_EXPERT"),
            collaborationForm("COLLABORATOR"));

    private static Dimensions collaborationForm(String duty) {
        return new Dimensions(duty, "多专家协同", "交接响应时效", "PERF_COLLABORATION", "SERVICE_RESPONSE",
                "画像维度：多专家协同、响应时效",
                "例如：对方整理了两组检测结果供我复核；我指出样本编号缺失后，他当天下午补齐了。");
    }
    @org.springframework.beans.factory.annotation.Autowired
    private EvaluationEligibility evaluation;
    private final ServiceFeedbackMapper mapper;
    @org.springframework.beans.factory.annotation.Autowired
    private WorkflowStore workflowStore;
    private final ServiceTaskService tasks;
    private final ServiceOperator operator;
    private final ExpertRiskReviewService riskReviewService;

    public ServiceFeedbackService(ServiceFeedbackMapper mapper, ServiceTaskService tasks,
            ServiceOperator operator, ExpertRiskReviewService riskReviewService) {
        this.mapper = mapper;
        this.tasks = tasks;
        this.operator = operator;
        this.riskReviewService = riskReviewService;
    }

    @Transactional(readOnly = true)
    public Overview overview(String orderId) {
        ServiceTask task = tasks.requireSection(orderId, "feedback");
        long user = operator.userId();
        var rule = mapper.rules().stream().findFirst().orElse(null);
        boolean closed = tasks.resultClosed(task);
        if (tasks.customerResultOnly(task)) {
            var ownRatings = mapper.ratings(orderId).stream()
                    .filter(r -> user == r.evaluator() && "CUSTOMER".equals(r.duty()))
                    .map(r -> new RatingRow(r.id(), r.expertId(), null, r.evaluator(), r.duty(), r.firstScore(),
                            r.secondScore(),
                            r.firstDimension(), r.secondDimension(), r.grounds(), null, null, null, r.status(),
                            r.createdTime(), r.memberId(), r.firstDimensionCode(), r.secondDimensionCode()))
                    .toList();
            var decisions = mapper.decisions(orderId).stream()
                    .map(d -> new ResultDecision(d.decisionId(), d.decision(), d.grounds(), null, d.createdTime()))
                    .toList();
            var customerForm = FORMS.stream().filter(f -> "CUSTOMER".equals(f.duty())).toList();
            return new Overview(decisions, ownRatings, List.of(), List.of(), customerForm, null,
                    List.of(), List.of(), List.of(), customerTargets(task), rule != null, closed, List.of());
        }
        boolean full = role(task, "BUSINESS") || role(task, "CREDIT_MANAGER");
        var rows = mapper.ratings(orderId).stream()
                .filter(r -> full || user == r.evaluator()
                        || (user == r.targetUser() && !Set.of("PENDING", "REJECTED").contains(r.status())))
                .toList();
        Set<String> visibleIds = rows.stream().map(RatingRow::id).collect(Collectors.toSet());
        var history = mapper.history(orderId).stream().filter(e -> visibleIds.contains(e.ratingId())).toList();
        var forms = FORMS.stream().filter(f -> role(task, f.duty())).toList();
        var noService = new java.util.ArrayList<Applicability>();
        if (role(task, "BUSINESS") && workflowStore != null)
            for (var m : task.getMembers()) {
                if (!EXPERT.contains(m.getResponsibility()) || evaluation.actualService(task, m)
                        || evaluation.contributorMembers(task).contains(m.getMemberId()))
                    continue;
                String reason = evaluation.noServiceReason(task, m);
                boolean rated = rows.stream()
                        .anyMatch(r -> "BUSINESS".equals(r.duty()) && m.getMemberId().equals(r.memberId())
                                && !Set.of("REJECTED", "OVERTURNED").contains(r.status()));
                if (reason != null || !rated)
                    noService.add(new Applicability(m.getMemberId(), m.getExpertId(), reason));
            }
        return new Overview((full || role(task, "CUSTOMER")) ? mapper.decisions(orderId) : List.of(), rows, history,
                totals(rows.stream().filter(r -> full || user == r.targetUser()).toList(), history),
                forms, rule, noService, role(task, "REPORT_REVIEWER") ? evaluation.contributors(task) : List.of(),
                timings(task, full, user),
                role(task, "CUSTOMER") && tasks.reportReady(task) ? customerTargets(task) : List.of(), rule != null,
                closed, role(task, "REPORT_REVIEWER") ? evaluation.contributorMembers(task) : List.of());
    }

    private boolean customerCanRate(ServiceTask task, ServiceTaskMember member, List<Long> contributors) {
        if (!EXPERT.contains(member.getResponsibility()) || operator.userId().equals(member.getUserId()))
            return false;
        if (contributors.contains(member.getMemberId()) || evaluation.actualService(task, member))
            return true;
        return activeExpert(member) && member.getConfirmedTime() != null
                && (workflowStore == null || evaluation.noServiceReason(task, member) == null);
    }

    private List<CustomerTarget> customerTargets(ServiceTask task) {
        var contributors = evaluation.contributorMembers(task);
        var targets = new java.util.LinkedHashMap<Long, CustomerTarget>();
        for (var member : task.getMembers()) {
            if (!customerCanRate(task, member, contributors))
                continue;
            var name = member.getExpertId();
            if (workflowStore != null) {
                name = workflowStore.db.queryForList(
                        """
                        select coalesce(nullif(trim(a.real_name),''),nullif(trim(u.nick_name),''))
                        from sys_user u left join expert_approved a on a.user_id=u.user_id
                        where u.user_id=? and u.dept_id=? and u.del_flag='0'
                        """,
                        String.class, member.getUserId(), task.getOrganizationId()).stream()
                        .filter(n -> n != null && !n.isBlank()).findFirst().orElse(name);
            }
            targets.put(member.getMemberId(), new CustomerTarget(member.getExpertId(), name,member.getMemberId()));
        }
        return List.copyOf(targets.values());
    }

    private List<Timing> timings(ServiceTask task, boolean full, long user) {
        var result = new java.util.ArrayList<Timing>();
        for (var member : task.getMembers()) {
            if (!EXPERT.contains(member.getResponsibility()) || !full && member.getUserId() != user)
                continue;
            var joined = member.getJoinedTime();
            var started = member.getConfirmedTime();
            Long elapsed = joined == null || started == null ? null
                    : java.time.Duration.between(joined, started).toMinutes();
            long overdue = workflowStore.db.queryForObject(
                    "select count(distinct node_code) from expert_service_notice where notice_kind='WATCH' and subject_id=? and member_id=? and watch_kind='OVERDUE'",
                    Long.class, task.getOrderId(), member.getMemberId());
            result.add(new Timing(member.getExpertId(), joined, started, elapsed, overdue));
        }
        return result;
    }

    public java.util.List<java.util.Map<String, Object>> versions() {
        return workflowStore.db.query(
                "select rule_version,neutral_score,low_threshold,enabled,is_demo from expert_service_credit_rule order by enabled desc,is_demo,rule_version desc",
                (r, i) -> {
                    var version = new java.util.LinkedHashMap<String, Object>();
                    version.put("rule_version", r.getObject("rule_version"));
                    version.put("neutral_score", r.getObject("neutral_score"));
                    version.put("low_threshold", r.getObject("low_threshold"));
                    version.put("enabled", r.getObject("enabled"));
                    version.put("is_demo", r.getObject("is_demo"));
                    return version;
                });
    }

    @Transactional
    public void publishRule(Rule rule) {
        check(rule != null && rule.version() != null && !rule.version().isBlank() && rule.version().length() <= 80
                && validScore(rule.neutralScore()) && validScore(rule.lowThreshold())
                && rule.lowThreshold() <= rule.neutralScore(), "评价规则参数无效");
        var db = workflowStore.db;
        db.update("update expert_service_credit_rule set enabled=0 where is_demo=0 and enabled=1");
        db.update(
                "insert into expert_service_credit_rule(rule_version,neutral_score,low_threshold,is_demo,enabled) values(?,?,?,0,1)",
                rule.version(), rule.neutralScore(), rule.lowThreshold());
    }

    /** 汇总可见范围内本工单的审核积分，撤销保留冲回事件。 */
    private List<CreditTotal> totals(List<RatingRow> rows, List<CreditEvent> history) {
        Map<String, List<RatingRow>> byExpert = rows.stream().collect(Collectors.groupingBy(RatingRow::expertId));
        return byExpert.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> {
            List<RatingRow> effective = entry.getValue().stream().filter(r -> EFFECTIVE.contains(r.status()))
                    .toList();
            Set<String> ids = entry.getValue().stream().map(RatingRow::id).collect(Collectors.toSet());
            int delta = history.stream().filter(e -> ids.contains(e.ratingId())).mapToInt(CreditEvent::delta).sum();
            Set<String> effectiveIds = effective.stream().map(RatingRow::id).collect(Collectors.toSet());
            int warnings = (int) history.stream().filter(e -> effectiveIds.contains(e.ratingId()))
                    .filter(e -> "LOW_SCORE".equals(e.warning())).map(CreditEvent::ratingId).distinct().count();
            return new CreditTotal(entry.getKey(), delta, effective.size(), warnings);
        }).toList();
    }

    @Transactional(readOnly = true)
    public CreditTotal creditSummary(String expertId) {
        return mapper.creditSummary(operator.organizationId(), expertId);
    }

    @Transactional(readOnly = true)
    public ProfileFeedback profileFeedback(long userId) {
        var ratings = mapper.profileRatings(operator.organizationId(), userId);
        var byOrder = ratings.stream().collect(Collectors.groupingBy(
                ProfileRating::orderId, LinkedHashMap::new, Collectors.toList()));
        var orders = byOrder.entrySet().stream().map(entry -> {
            List<ProfileRating> evidence = entry.getValue();
            int delta = evidence.stream().mapToInt(ProfileRating::creditDelta).sum();
            int warnings = (int) evidence.stream().filter(ProfileRating::lowScoreWarning).count();
            return new OrderFeedback(entry.getKey(), delta, warnings, evidence);
        }).toList();
        return new ProfileFeedback(userId, orders);
    }

    @Transactional(readOnly = true)
    public List<Long> expertIdsInCurrentOrganization() {
        return mapper.selectExpertIdsByOrganization(operator.organizationId());
    }

    @Transactional
    public void decide(String orderId, Decision input) {
        ServiceTask task = lock(orderId);
        requireRole(task, "CUSTOMER");
        check(!Set.of("TERMINATED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus()), "终止后不再新增结果决定");
        requireReport(task);
        check(input != null && ("CONFIRMED".equals(input.decision()) || "RETURNED".equals(input.decision())),
                "办理决定无效");
        if ("RETURNED".equals(input.decision()))
            checkText(input.grounds());
        String grounds = input.grounds() == null ? "" : input.grounds().strip();
        check(grounds.length() <= 1000, "结果说明不能超过 1000 字");
        var decisions = mapper.decisions(orderId);
        if (!decisions.isEmpty()) {
            String last = decisions.getLast().decision();
            check(!"CONFIRMED".equals(last), "需求方已确认服务结果");
            check(!Set.of("RETURNED", "CORRECTION_REQUESTED").contains(last), "等待经办说明或报告更正结果");
            check(!last.equals(input.decision()), "已登记相同的服务结果决定");
        }
        check(mapper.insertDecision(orderId,new Decision(input.decision(),grounds),operator.userId()) == 1, "当前正式成果版本不存在");
        mapper.updateOrder(orderId, task.getEvaluationStatus());
        timeline(orderId, "RESULT_" + input.decision(),
                "CONFIRMED".equals(input.decision()) ? "需求方确认服务结果" : "需求方退回服务结果");
    }

    @Transactional
    public void replyToReturn(String order, Decision input) {
        var task = lock(order);
        requireRole(task, "BUSINESS");
        validate(input, Set.of("EXPLAINED", "CORRECTION_REQUESTED"));
        var decisions = mapper.decisions(order);
        check(!decisions.isEmpty() && "RETURNED".equals(decisions.getLast().decision()), "请先确认当前结果已由需求方退回");
        check(mapper.insertDecision(order,input,operator.userId()) == 1, "当前正式成果版本不存在");
        timeline(order, "RESULT_" + input.decision(), input.grounds());
    }

    @Transactional
    public String rate(String orderId, Rating input) {
        ServiceTask task = lock(orderId);
        if (tasks.customerResultOnly(task) && (input == null || !"CUSTOMER".equals(input.duty()))) {
            throw new ServiceException("仅可填写本人对服务的评价", 403);
        }
        requireReport(task);
        check(!Set.of("TERMINATED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus()), "终止后不再新增评价");
        check(input != null && validScore(input.firstScore()) && validScore(input.secondScore()),
                "两个维度均须填写 1 至 5 分");
        checkText(input.grounds());
        Dimensions form = FORMS.stream().filter(f -> f.duty().equals(input.duty())).findFirst()
                .orElseThrow(() -> new ServiceException("评价主体职责无效"));
        requireRole(task, form.duty());
        if ("REPORT_REVIEWER".equals(form.duty()))
            check(workflowStore != null && workflowStore.exists(
                    "select count(*) from expert_service_report_contributor where expert_id=? and file_id=(select report_version from expert_service_report_event where order_id=? and report_status='APPROVED' order by sequence_id desc limit 1)",
                    input.expertId(), orderId), "仅能以报告复核职责评价当前成果贡献者");
        var experts = task.getMembers().stream().filter(m -> EXPERT.contains(m.getResponsibility())).toList();
        var customerContributors = "CUSTOMER".equals(form.duty()) ? evaluation.contributorMembers(task) : List.<Long>of();
        var matching = experts.stream().filter(m -> m.getExpertId().equals(input.expertId()))
                .filter(m -> input.memberId() == null || m.getMemberId().equals(input.memberId()))
                .filter(m -> !"CUSTOMER".equals(form.duty()) || customerCanRate(task, m, customerContributors))
                .toList();
        check(matching.size() == 1, "请选择本工单唯一的被评价任职");
        var target = matching.getFirst();
        if ("REPORT_REVIEWER".equals(form.duty()))
            check(evaluation.contributorMembers(task).contains(target.getMemberId()), "该次任职未参与当前正式成果");
        if ("BUSINESS".equals(form.duty()))
            check(evaluation.actualService(task, target) || evaluation.contributorMembers(task).contains(target.getMemberId())
                    || evaluation.noServiceReason(task,target) == null, "本次任职已确认未履约");
        check(experts.stream().noneMatch(m -> operator.userId().equals(m.getUserId())
                && m.getExpertId().equals(target.getExpertId())), "不能评价本人");
        check(mapper.ratings(orderId).stream().noneMatch(r -> r.expertId().equals(input.expertId())
                && ("REPORT_REVIEWER".equals(input.duty()) || target.getMemberId().equals(r.memberId()))
                && input.duty().equals(r.duty()) && operator.userId().equals(r.evaluator())
                && !Set.of("REJECTED", "OVERTURNED").contains(r.status())),
                "已提交对该专家的评价");
        Rule rule = mapper.rules().stream().findFirst()
                .orElseThrow(() -> new ServiceException("尚未启用评价信用规则"));
        String id = UUID.randomUUID().toString();
        mapper.insertRating(orderId, id, input, form, rule, target.getMemberId(), target.getUserId(), operator.userId());
        record(task, id, "RATED", input.grounds(), 0, null, "已提交专家服务评价");
        return id;
    }

    @Transactional
    public void review(String orderId, String id, Decision input) {
        ServiceTask task = lock(orderId);
        requireRole(task, "CREDIT_MANAGER");
        RatingRow rating = find(orderId, id);
        independent(rating);
        check("PENDING".equals(rating.status()), "该评价已审核");
        validate(input, Set.of("APPROVED", "REJECTED"));
        boolean accepted = "APPROVED".equals(input.decision());
        int score = rating.roundedScore();
        mapper.setRatingStatus(id, input.decision());
        record(task, id, "REVIEW_" + input.decision(), input.grounds(),
                accepted ? score - rating.neutralScore() : 0,
                accepted && rating.triggersWarning() ? "LOW_SCORE" : null,
                accepted ? "评价审核通过，已按锁定规则计入本工单信用" : "评价审核退回");
    }

    @Transactional
    public void appeal(String orderId, String id, Note input) {
        ServiceTask task = lock(orderId);
        if (tasks.customerResultOnly(task))
            throw new ServiceException("仅被评价专家本人可以提出申诉", 403);
        RatingRow rating = find(orderId, id);
        if (!operator.userId().equals(rating.targetUser())
                || task.getMembers().stream().noneMatch(m -> EXPERT.contains(m.getResponsibility())
                        && operator.userId().equals(m.getUserId()) && rating.expertId().equals(m.getExpertId()))) {
            throw new ServiceException("仅被评价专家本人可以提出申诉", 403);
        }
        check("APPROVED".equals(rating.status()), "该评价当前不能提出申诉");
        checkText(input == null ? null : input.grounds());
        mapper.setRatingStatus(id, "APPEALED");
        record(task, id, "APPEAL_OPENED", input.grounds(), 0, null, "被评价专家已提交申诉");
    }

    @Transactional
    public void resolve(String orderId, String id, Decision input) {
        ServiceTask task = lock(orderId);
        requireRole(task, "CREDIT_MANAGER");
        RatingRow rating = find(orderId, id);
        independent(rating);
        check("APPEALED".equals(rating.status()), "没有待处理的申诉");
        validate(input, Set.of("UPHELD", "OVERTURNED"));
        boolean revoked = "OVERTURNED".equals(input.decision());
        if (revoked)
            riskReviewService.cancelOpenForRevokedRating(
                    id, operator.userId(), operator.username(), input.grounds());
        mapper.setRatingStatus(id, input.decision());
        record(task, id, "APPEAL_" + input.decision(), input.grounds(),
                revoked ? rating.neutralScore() - rating.roundedScore() : 0, null,
                revoked ? "申诉成立，已追加信用冲回记录" : "申诉处理完毕，维持原评价");
    }

    private void record(ServiceTask task, String id, String kind, String note, int delta, String warning,
            String summary) {
        record(task, id, kind, note, delta, warning, summary, operator.userId(), operator.username());
    }

    private void record(ServiceTask task, String id, String kind, String note, int delta, String warning,
            String summary, long actor, String actorName) {
        String orderId = task.getOrderId();
        mapper.event(id, kind, note, delta, warning, actor);
        var rows = mapper.ratings(orderId);
        String status;
        if (rows.stream().anyMatch(r -> "APPEALED".equals(r.status())))
            status = "APPEAL_PENDING";
        else if (rows.stream().anyMatch(r -> "PENDING".equals(r.status())))
            status = "PENDING_REVIEW";
        else {
            boolean all = evaluation.requiredEvaluationsComplete(task);
            status = all ? "REVIEWED" : "COLLECTING";
        }
        mapper.updateOrder(orderId, status);
        mapper.timeline(orderId, kind, summary, actor, actorName);
    }

    @Transactional
    public void markNoService(String order, Applicability input) {
        var task = lock(order);
        requireReport(task);
        requireRole(task, "BUSINESS");
        check(!"TERMINATED".equals(task.getExecutionStatus()) && input != null, "工单已终止");
        checkText(input.reason());
        var m = task.getMembers().stream()
                .filter(x -> EXPERT.contains(x.getResponsibility()) && x.getMemberId().equals(input.memberId()))
                .findFirst().orElseThrow(() -> new ServiceException("任职不存在"));
        check(!evaluation.actualService(task, m) && !evaluation.contributorMembers(task).contains(m.getMemberId()), "存在履约或报告贡献，须按实际服务评价");
        check(evaluation.noServiceReason(task, m) == null, "本次任职已有核实结果");
        workflowStore.db.update(
                "update expert_service_member set evaluation_reason=?,registered_by=?,registered_at=current_timestamp where member_id=?",
                input.reason(), operator.userId(), m.getMemberId());
        timeline(order, "EVALUATION_NOT_APPLICABLE", m.getExpertId() + "：" + input.reason());
        if (evaluation.requiredEvaluationsComplete(task))
            mapper.updateOrder(order, "REVIEWED");
    }

    private ServiceTask lock(String orderId) {
        mapper.lockOrder(orderId);
        ServiceTask task = tasks.settlementTask(orderId);
        check(!Set.of("ARCHIVED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus()), "工单已归档");
        return task;
    }

    private void timeline(String orderId, String kind, String summary) {
        mapper.timeline(orderId, kind, summary, operator.userId(), operator.username());
    }

    private boolean role(ServiceTask task, String duty) {
        return task.getMembers().stream().anyMatch(m -> "ACTIVE".equals(m.getMemberStatus())
                && duty.equals(m.getResponsibility()) && operator.userId().equals(m.getUserId()));
    }

    private boolean activeExpert(ServiceTaskMember member) {
        return "ACTIVE".equals(member.getMemberStatus()) && EXPERT.contains(member.getResponsibility());
    }

    private void independent(RatingRow row) {
        if (operator.userId().equals(row.evaluator()) || operator.userId().equals(row.targetUser()))
            throw new ServiceException("不得审核或处置与本人相关的评价", 403);
    }

    private RatingRow find(String orderId, String id) {
        return mapper.ratings(orderId).stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> new ServiceException("本工单没有该评价"));
    }

    private void requireRole(ServiceTask task, String duty) {
        if (!role(task, duty))
            throw new ServiceException("当前任务职责无权办理此操作", 403);
    }

    private static void requireReport(ServiceTask task) {
        check(Set.of("APPROVED", "ARCHIVED").contains(task.getReportStatus()), "请等待正式报告审核通过");
    }

    private static boolean validScore(Integer score) {
        return score != null && score >= 1 && score <= 5;
    }

    private static void validate(Decision input, Set<String> allowed) {
        check(input != null && input.decision() != null && allowed.contains(input.decision()), "办理决定无效");
        checkText(input.grounds());
    }

    private static void checkText(String value) {
        check(value != null && !value.isBlank() && value.length() <= 1000, "请填写 1 至 1000 字的办理依据");
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new ServiceException(message);
    }
}
