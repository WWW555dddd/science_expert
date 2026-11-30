package com.ruoyi.expert.service;

import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;

/** One state projection supplies both current actions and persisted reminders. */
@Service
public class WorkflowNotificationService {
    private final WorkflowStore store;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    ServiceTaskService tasks;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    SettlementEligibility finance;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    EvaluationEligibility feedback;
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    ServiceReportService reports;
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    ServiceCoordinationService coordination;

    public WorkflowNotificationService(WorkflowStore store) {
        this.store = store;
    }

    public record Owner(long userId, String role, String name) {
    }

    public record Action(String key, String stage, String recordId, String title, String description,
            List<Owner> owners, LocalDateTime dueTime, String section, String button) {
    }

    public record ViewAction(String key, String stage, String recordId, String title, String description,
            List<Owner> owners, LocalDateTime dueTime, String section, String button, boolean actionable) {
    }

    private static String s(Map<String, Object> row, String key) {
        var v = row.get(key);
        return v == null ? "" : v.toString();
    }

    private static long n(Map<String, Object> row, String key) {
        var v = row.get(key);
        return v instanceof Number x ? x.longValue() : 0;
    }

    private static LocalDateTime time(Object value) {
        return value instanceof java.sql.Timestamp t ? t.toLocalDateTime()
                : value instanceof LocalDateTime t ? t : null;
    }

    private List<Map<String, Object>> rows(String sql, Object... args) {
        return store.db.queryForList(sql, args);
    }

    private boolean exists(String sql, Object... args) {
        return store.exists(sql, args);
    }

    public String account(long user) {
        try {
            var names = rows("select user_name,nick_name from sys_user where user_id=?", user);
            if (!names.isEmpty()) {
                var r = names.getFirst();
                return s(r, "nick_name") + "（" + s(r, "user_name") + "）";
            }
        } catch (BadSqlGrammarException legacy) {
            /* Minimal historic identity source: retain its identifier. */ }
        return "账号 " + user;
    }

    public static String roleName(String role) {
        return switch (role) {
        case "BUSINESS" -> "业务经办";
        case "LEAD_EXPERT" -> "责任专家";
        case "COLLABORATOR" -> "协作专家";
        case "CUSTOMER" -> "需求方";
        case "FINANCE_REVIEWER" -> "财务人员";
        case "REPORT_REVIEWER" -> "报告人员";
        case "CREDIT_MANAGER" -> "评价与信用管理人员";
        case "EXPERT" -> "专家";
        default -> "办理人";
        };
    }

    private List<Owner> duty(String order, String role, long... excluded) {
        Set<Long> omit = new HashSet<>();
        for (long v : excluded)
            omit.add(v);
        return store.activeDuty(order, role)
                .stream().filter(u -> !omit.contains(u)).map(u -> new Owner(u, roleName(role), account(u)))
                .toList();
    }

    private List<Owner> person(long user, String role) {
        return List.of(new Owner(user, roleName(role), account(user)));
    }

    private String expertRole(String order, long user) {
        var roles = store.db.queryForList(
                "select responsibility from expert_service_member where order_id=? and user_id=? and responsibility in ('LEAD_EXPERT','COLLABORATOR') order by member_id desc limit 1",
                String.class, order, user);
        return roles.isEmpty() ? "EXPERT" : roles.getFirst();
    }

    private void add(List<Action> result, String key, String stage, String record, String title, String desc,
            List<Owner> owners, LocalDateTime due, String section, String button) {
        result.add(new Action(key, stage, record, title, desc, owners, due, section, button));
    }

    public List<Action> actions(String order) {
        var orders = rows("select * from expert_service_order where order_id=?", order);
        if (orders.isEmpty())
            return List.of();
        var o = orders.getFirst();
        String execution = s(o, "execution_status"), report = s(o, "report_status");
        if (Set.of("ARCHIVED", "TERMINATED_ARCHIVED").contains(execution))
            return List.of();
        boolean terminated = store.terminated(order),
                reportPassed = Set.of("APPROVED", "ARCHIVED").contains(report);
        var out = new ArrayList<Action>();
        if (!terminated) {
            var replacing = store.replacingExperts(order);
            boolean pendingPlan = exists("select count(*) from expert_service_node_plan where order_id=? and plan_status='PENDING'", order);
            for (var a : rows("select invitation_id,user_id from expert_service_assignment_confirmation where order_id=? and confirmed_at is null", order))
                add(out, "confirm-arrangement:"+s(a,"invitation_id"), "ASSIGNMENT_CONFIRM", s(a,"invitation_id"), "补签并确认外部派单",
                        "请查阅协议及需求材料。",person(n(a,"user_id"),"专家"), time(o.get("planned_end")), "invitations","查看协议");
            if (pendingPlan && !exists("select count(*) from expert_service_assignment_confirmation where order_id=? and confirmed_at is null", order)) {
                var experts=rows("select user_id,responsibility from expert_service_member where order_id=? and member_status='ACTIVE' and responsibility in ('LEAD_EXPERT','COLLABORATOR')",order);
                for (var expert:experts)
                    if (experts.size()==1 || "LEAD_EXPERT".equals(s(expert,"responsibility")))
                        add(out,"node-plan","NODE_PLAN",order,"确认执行节点计划","请从模板选择执行节点、负责人和期限。",
                                person(n(expert,"user_id"),s(expert,"responsibility")),time(o.get("planned_end")),"execution","安排执行计划");
            }
            for (var m : rows(
                    "select * from expert_service_member where order_id=? and member_status='ACTIVE' and responsibility in ('LEAD_EXPERT','COLLABORATOR') and confirmed_time is null",
                    order))
                if (!pendingPlan && !replacing.contains(n(m, "user_id")))
                    add(out, "start:" + n(m, "member_id"), "START", s(m, "member_id"), "开始执行本人任务",
                            "请查看本人执行节点及已授权交接材料。", person(n(m, "user_id"), s(m, "responsibility")),
                            time(o.get("planned_end")), "execution", "开始执行");
            for (var node : rows(
                    "select n.* from expert_service_node n where n.order_id=? and n.node_status not in ('COMPLETED','CANCELLED') and exists(select 1 from expert_service_member m where m.order_id=n.order_id and m.user_id=n.responsible_user_id and m.member_status='ACTIVE' and m.confirmed_time is not null)",
                    order)) {
                if (replacing.contains(n(node, "responsible_user_id"))
                        || store.pausedNodes(order).contains(s(node, "node_code")))
                    continue;
                add(out, "node:" + s(node, "node_code") + ":" + s(node, "version"), "PROGRESS",
                        s(node, "node_code"), "更新节点：" + s(node, "node_name"), "请登记实际进度，可补交过程材料。",
                        person(n(node, "responsible_user_id"), expertRole(order, n(node, "responsible_user_id"))),
                        time(node.get("planned_end")), "execution", "更新进度");
            }
            if (reports != null)
                for (var item : reports.pending(order)) {
                    add(out, "report:" + item.key(), "REPORT", item.recordId(), item.title(), item.description(),
                            person(item.userId(), item.role()), null, "report", item.title());
                }
        }
        for (var b : rows("select * from expert_service_budget where order_id=? and status='PENDING'", order))
            add(out, "budget:" + s(b, "budget_id"), "BUDGET_REVIEW", s(b, "budget_id"), "审核预算调整", "待审调整尚未增加可用额度。",
                    budgetReviewers(order, n(b, "applicant")), null, "finance", "审核预算调整");
        for (var i : rows(
                "select i.*,c.case_status from expert_service_issue i left join expert_service_coordination c on c.case_id=i.case_id where i.order_id=? and i.issue_status in ('PENDING','CONTACTED','PAUSED','REPLACING','RESUME_PENDING','AWAITING_ADJUSTMENT')",
                order)) {
            String id = s(i, "issue_id"), state = s(i, "issue_status"), cs = s(i, "case_status");
            var events = rows("select * from expert_service_issue_event where issue_id=? order by event_id desc",
                    id);
            var contact = events.stream().filter(e -> s(e, "event_type").equals("CONTACTED")).findFirst();
            boolean awaitReply = contact.isPresent() && contact.get().get("reply_deadline") != null
                    && events.stream()
                            .noneMatch(e -> n(e, "event_id") > n(contact.get(), "event_id")
                                    && Set.of("REPLIED", "CONTINUE", "ADJUST", "REPLACE", "TERMINATE")
                                            .contains(s(e, "event_type")));
            String round = events.isEmpty() ? "0" : s(events.getFirst(), "event_id");
            if (awaitReply && Set.of("CONTACTED", "PAUSED").contains(state))
                add(out, "reply:" + id + ":" + s(contact.get(), "event_id"), "ISSUE_REPLY", id, "回复经办核实事项",
                        "经办已明确要求补充回复，请查看联系记录。",
                        person(n(i, "applicant_id"), expertRole(order, n(i, "applicant_id"))),
                        time(contact.get().get("reply_deadline")), "coordination", "补充回复");
            else if (Set.of("RESUME_PENDING", "AWAITING_ADJUSTMENT").contains(state)) {
                add(out, "arrange:" + id, "WAIT_ARRANGEMENT", id, "等待安排变更生效", "正式期限及分工将随安排回执自动更新。", List.of(), null,
                        "coordination", "查看进度");
            } else if (state.equals("REPLACING")) {
                // 同一接续请求的操作由协调记录生成，包括没有主动退出申请的失联分支。
            } else
                add(out, "issue:" + id + ":" + round, "ISSUE_DECISION", id,
                        state.equals("PAUSED") ? "决定恢复、重排或终止" : "核实并处理专家事项", "请记录联系与核实事实，并作出明确决定。",
                        duty(order, "BUSINESS"), null, "coordination", "核实与决定");
        }
        for (var row : rows(
                "select case_id,case_status from expert_service_coordination where order_id=? and case_status in ('VERIFIED','STALE','REQUESTED','PROPOSED','CONFIRMING','INVITED')",
                order)) {
            String id = s(row, "case_id"), status = s(row, "case_status");
            boolean local = coordination != null && coordination.localArrangement();
            boolean actionable = Set.of("PROPOSED", "VERIFIED", "STALE").contains(status)
                    || local && status.equals("REQUESTED");
            String title = switch (status) {
            case "PROPOSED" -> "确认接续安排与材料交接";
            case "INVITED" -> "等待接续专家回复";
            case "CONFIRMING" -> "等待正式交接生效";
            case "REQUESTED" -> local ? "选择接续专家并邀请" : "等待接续方案";
            default -> "办理重新安排";
            };
            add(out, "handoff:" + id + ":" + status, "HANDOFF", id, title, title,
                    actionable ? duty(order, "BUSINESS") : List.of(), null, "coordination",
                    actionable ? title : "查看进度");
        }
        for (var row : rows(
                "select i.invitation_id,i.user_id,i.expires_at from expert_service_replacement_invitation i join expert_service_coordination c on c.case_id=i.case_id join expert_service_order o on o.order_id=i.order_id where i.order_id=? and c.case_status='INVITED' and o.execution_status in ('WAIT_CONFIRM','IN_PROGRESS') and i.cancelled_at is null and i.reply_status='PENDING' and i.expires_at>?",
                order, store.now()))
            add(out, "replacement-invite:" + s(row, "invitation_id"), "INVITATION_REPLY", s(row, "invitation_id"),
                    "请回复接续邀请", "请核对接续任务后接受或拒绝。", person(n(row, "user_id"), "EXPERT"), time(row.get("expires_at")),
                    "invitations", "回复邀请");
        var eligibleBatches = tasks != null && finance != null
                ? finance.availableClaimBatches(tasks.internalTask(order))
                : null;
        for (var m : rows(
                "select * from expert_service_member where order_id=? and responsibility in ('LEAD_EXPERT','COLLABORATOR')",
                order)) {
            long member = n(m, "member_id"), user = n(m, "user_id");
            if (exists(
                    "select count(*) from expert_service_member where order_id=? and user_id=? and division_version=? and responsibility in ('LEAD_EXPERT','COLLABORATOR') and member_id<?",
                    order, user, s(m, "division_version"), member))
                continue;
            boolean exceptional = terminated || !s(m, "member_status").equals("ACTIVE");
            boolean done = !exists(
                    "select count(*) from expert_service_node where order_id=? and responsible_user_id=? and node_status not in ('COMPLETED','CANCELLED')",
                    order, user);
            if (eligibleBatches != null ? eligibleBatches.stream().noneMatch(b -> b.memberId() == member)
                    : !(exceptional || done && reportPassed))
                continue;
            if (exists(
                    "select count(*) from expert_service_claim_member l join expert_service_expense c on c.claim_id=l.claim_id where l.member_id=? and c.status<>'REJECTED'",
                    member))
                continue;
            long round = store.db.queryForObject(
                    "select count(*) from expert_service_claim_member where member_id=?", Long.class, member);
            var owners = new ArrayList<>(person(user, s(m, "responsibility")));
            owners.addAll(duty(order, "BUSINESS", user).stream().filter(p -> canDelegate(p.userId())).toList());
            add(out, "claim:" + member + ":" + round, "CLAIM", Long.toString(member),
                    exceptional ? "申报本次任职结算" : "申报服务费用",
                    exceptional ? "按交接前实际工作和差旅申报。专家本人也可确认本次任职无费用，确认后结清。" : "专家本人可按本次任职申报实际费用，授权经办可代报。", owners,
                    null, "finance", "申报费用");
        }
        for (var c : rows(
                "select c.*, case when c.waiver=1 then 1 else 0 end as is_waiver from expert_service_expense c where order_id=?",
                order)) {
            String status = s(c, "status"), id = s(c, "claim_id");
            if (!Set.of("PENDING", "PRECHECKED")
                    .contains(status))
                continue;
            if (n(c, "is_waiver") == 1 && Set.of("PENDING", "PRECHECKED").contains(status)) {
                add(out, "waiver:" + id, "CLAIM", id, "核对本人任职费用", "可确认原无费用记录，或按实际服务和差旅重新申报。",
                        person(n(c, "beneficiary"), "EXPERT"), null, "finance", "核对费用");
                continue;
            }
            boolean finalReview = "PRECHECKED".equals(status);
            String title = finalReview ? "高级财务复审费用及凭证" : "初审费用及凭证";
            var owners = store.expenseReviewers(order, finalReview).stream()
                    .filter(u -> u != n(c, "applicant") && u != n(c, "beneficiary")
                            && (!finalReview || u != n(c, "first_reviewer")))
                    .map(u -> new Owner(u, finalReview ? "高级财务" : "初审财务", account(u))).toList();
            if ("PRECHECKED".equals(status) && owners.isEmpty()
                    && exists("select count(*) from expert_service_preparation where order_id=?", order))
                add(out, "expense-staff:" + id, "STAFFING", id, "增补费用复核人员", "请在原需求与办理人员中指定独立的高级财务复审人。",
                        duty(order, "BUSINESS"), null, "preparation", "指定复核人员");
            add(out, "expense:" + id + ":" + status, "EXPENSE_" + status, id, title, "按申报明细核验每一项金额和依据。",
                    owners, null, "finance", title);
        }
        if (reportPassed && !terminated) {
            var decisions = rows(
                    "select decision from expert_service_result_decision where order_id=? order by decision_id desc limit 1",
                    order);
            String resultState = decisions.isEmpty() ? "" : s(decisions.getFirst(), "decision");
            if (resultState.equals("RETURNED"))
                add(out, "result-check:" + reportRound(order), "RESULT_VERIFY", order, "核实需求方退回原因",
                        "可补充说明或要求外部更正报告，不能直接改专业结论。", duty(order, "BUSINESS"), null, "feedback", "核实结果");
            else if (!Set.of("CONFIRMED", "CORRECTION_REQUESTED").contains(resultState))
                add(out, "result:" + reportRound(order) + ":" + store.db.queryForObject(
                        "select count(*) from expert_service_result_decision where order_id=?", Long.class, order),
                        "RESULT_CONFIRM", reportRound(order), "确认服务结果", "正式报告已通过，可以确认结果并分别填写评价，无需等待付款。",
                        duty(order, "CUSTOMER"), null, "feedback", "确认结果");
            for (var member : rows(
                    "select * from expert_service_member where order_id=? and responsibility in ('LEAD_EXPERT','COLLABORATOR')",
                    order))
                for (String role : List.of("BUSINESS", "REPORT_REVIEWER")) {
                    var full = tasks == null ? null : tasks.internalTask(order);
                    var appointment = full == null ? null
                            : full.getMembers().stream().filter(x -> x.getMemberId() == n(member, "member_id"))
                                    .findFirst().orElse(null);
                    boolean contributed = exists(
                            "select count(*) from expert_service_report_contribution where expert_id=? and (member_id=? or member_id is null) and version_key=(select report_version from expert_service_report_event where order_id=? and report_status='APPROVED' order by sequence_id desc limit 1)",
                            s(member, "expert_id"), n(member, "member_id"), order);
                    if (exists(
                            "select count(*) from expert_service_evaluation where order_id=? and expert_id=? and duty=? and (duty='REPORT_REVIEWER' or member_id=?) and rating_status in ('PENDING','APPROVED','APPEALED','UPHELD')",
                            order, s(member, "expert_id"), role,n(member,"member_id")))
                        continue;
                    boolean served = contributed
                            || (appointment != null && feedback != null ? feedback.actualService(full, appointment)
                                    : member.get("confirmed_time") != null);
                    boolean applicable = role.equals("BUSINESS") ? served : contributed;
                    if (role.equals("BUSINESS") && !served && appointment != null && feedback != null
                            && feedback.noServiceReason(full, appointment) == null)
                        add(out, "service-evidence:" + s(member, "member_id"), "EVALUATION_APPLICABILITY",
                                s(member, "member_id"), "核实履约记录：" + account(n(member, "user_id")),
                                "现有记录无法确定本次任职是否实际提供服务。", duty(order, "BUSINESS"), null, "feedback", "核实履约记录");
                    if (!applicable)
                        continue;
                    long ratingRound = store.db.queryForObject(
                            "select count(*) from expert_service_evaluation where order_id=? and expert_id=? and duty=?",
                            Long.class, order, s(member, "expert_id"), role);
                    add(out, "evaluate:" + role + ":" + s(member, "member_id") + ":" + reportRound(order) + ":"
                            + ratingRound, "EVALUATE", s(member, "member_id"), "评价 " + account(n(member, "user_id")),
                            "按实际履约或正式报告贡献填写适用评价。", duty(order, role, n(member, "user_id")), null, "feedback",
                            "填写评价");
                }
        }
        for (var f : rows(
                "select * from expert_service_evaluation where order_id=? and rating_status in ('PENDING','APPEALED')",
                order))
            add(out, "rating:" + s(f, "rating_id") + ":" + s(f, "rating_status"), "RATING_REVIEW",
                    s(f, "rating_id"), s(f, "rating_status").equals("APPEALED") ? "处理专家评价申诉" : "审核专家评价",
                    "请核对事实、评价规则版本及依据。", duty(order, "CREDIT_MANAGER", n(f, "evaluator"), n(f, "target_user")), null,
                    "feedback", "办理评价审核");
        boolean pending = out.stream().anyMatch(a -> !Set.of("PROGRESS", "REPORT", "EVALUATE").contains(a.stage()));
        if (tasks != null ? tasks.readyToArchive(tasks.internalTask(order))
                : !pending && !store.unsettled(order) && (terminated || execution.equals("COMPLETED")
                        && reportPassed && s(o, "evaluation_status").equals("REVIEWED")
                        && exists(
                                "select count(*) from expert_service_result_decision where order_id=? and decision='CONFIRMED' and decision_id=(select max(decision_id) from expert_service_result_decision where order_id=?)",
                                order, order)))
            add(out, "archive:" + execution, "ARCHIVE", order, "确认工单归档", "执行、结算及适用的前置事项已完成，请核对后归档。",
                    duty(order, "BUSINESS"), null, "history", "归档工单");
        return out;
    }

    private List<Owner> budgetReviewers(String order, long applicant) {
        var beneficiaries = new HashSet<>(store.db.queryForList("""
                select distinct user_id from expert_service_member
                where order_id=? and responsibility in ('LEAD_EXPERT','COLLABORATOR')
                """, Long.class, order));
        return duty(order, "FINANCE_REVIEWER", applicant).stream()
                .filter(owner -> !beneficiaries.contains(owner.userId())).toList();
    }

    private boolean canDelegate(long user) {
        try {
            return exists(
                    "select count(*) from sys_user_role ur join sys_role_menu rm on rm.role_id=ur.role_id join sys_menu m on m.menu_id=rm.menu_id where ur.user_id=? and m.perms='expert:service:expense:delegate'",
                    user);
        } catch (BadSqlGrammarException legacy) {
            return false;
        }
    }

    private String reportRound(String order) {
        return String.valueOf(store.db.queryForObject(
                "select coalesce(max(sequence_id),0) from expert_service_report_event where order_id=?", Long.class,
                order));
    }

    public List<ViewAction> current(String order, long user, boolean personalOnly) {
        return actions(order).stream().filter(a -> visible(order, user, a, personalOnly))
                .map(a -> new ViewAction(a.key(), a.stage(), a.recordId(), a.title(), a.description(), a.owners(),
                        a.dueTime(), a.section(), a.button(),
                        a.owners().stream().anyMatch(p -> p.userId() == user)))
                .toList();
    }

    private boolean visible(String order, long user, Action a, boolean retired) {
        boolean owns = a.owners().stream().anyMatch(p -> p.userId() == user);
        if (owns)
            return true;
        boolean business = hasDuty(order, user, "BUSINESS"), financial = hasDuty(order, user, "FINANCE_REVIEWER");
        if (business && !retired)
            return true;
        if (a.section().equals("finance")) {
            if (financial && !retired)
                return true;
            if (a.stage().equals("BUDGET_REVIEW"))
                return false;
            return exists(
                    "select count(*) from expert_service_expense where order_id=? and claim_id=? and (beneficiary=? or applicant=?)",
                    order, a.recordId(), user, user);
        }
        if (retired)
            return a.section().equals("feedback") && exists(
                    "select count(*) from expert_service_evaluation where order_id=? and rating_id=? and target_user=? and rating_status not in ('PENDING','REJECTED')",
                    order, a.recordId(), user);
        if (a.section().equals("coordination"))
            return exists(
                    "select count(*) from expert_service_issue where order_id=? and (issue_id=? or case_id=?) and applicant_id=?",
                    order, a.recordId(), a.recordId(), user);
        if (a.section().equals("execution"))
            return hasDuty(order, user, "LEAD_EXPERT");
        if (a.section().equals("feedback"))
            return hasDuty(order, user, "CREDIT_MANAGER")
                    || a.stage().equals("RESULT_CONFIRM") && hasDuty(order, user, "CUSTOMER")
                    || exists(
                            "select count(*) from expert_service_evaluation where order_id=? and rating_id=? and (evaluator=? or target_user=? and rating_status not in ('PENDING','REJECTED'))",
                            order, a.recordId(), user, user);
        return a.section().equals("history");
    }

    private boolean hasDuty(String order, long user, String duty) {
        return store.activeDuty(order, duty).contains(user);
    }

    @Transactional
    public void syncOrder(String order) {
        var orders = rows("select organization_id from expert_service_order where order_id=? for update", order);
        if (orders.isEmpty())
            return;
        sync("ORDER", order, n(orders.getFirst(), "organization_id"), actions(order));
        for (var b : rows(
                "select * from expert_service_budget where order_id=? and status in ('APPROVED','REJECTED')",
                order)) {
            var recipients = new HashSet<Long>();
            recipients.add(n(b, "applicant"));
            duty(order, "BUSINESS").forEach(u -> recipients.add(u.userId()));
            for (long u : recipients)
                result(order, "budget:" + s(b, "budget_id") + ":" + s(b, "status"), u,
                        s(b, "status").equals("APPROVED") ? "预算调整已批准" : "预算调整已退回", s(b, "review_note"), "finance",
                        s(b, "budget_id"));
        }
        for (var e : rows(
                "select e.*,c.beneficiary,c.applicant from expert_service_expense_event e join expert_service_expense c on c.claim_id=e.claim_id where c.order_id=? and e.event_type in ('REJECTED','PAID','PART_PAID','PAYMENT_FAILED','RECONCILED','DISPUTED','RECEIPT_CREDIT','RECEIPT_FINAL_CREDIT','RECEIPT_FAILURE','RECEIPT_REVERSAL')",
                order)) {
            var users = new HashSet<Long>();
            users.add(n(e, "beneficiary"));
            if (s(e, "event_type").equals("REJECTED"))
                users.add(n(e, "applicant"));
            for (long u : users)
                result(order, "expense-event:" + s(e, "event_id"), u,
                        s(e, "event_type").equals("REJECTED") ? "费用申报已退回" : "本人费用收款进度已更新", s(e, "note"), "finance",
                        s(e, "claim_id"));
        }
    }

    public void syncPreparation(String id) {
        var list = rows("select * from expert_service_preparation where preparation_id=? for update", id);
        if (list.isEmpty())
            return;
        var p = list.getFirst();
        long org = n(p, "organization_id");
        var actions = preparationActions(id, p);
        sync("PREPARATION", id, org, actions);
        for (var decision : rows("select * from expert_service_demand_intake where preparation_id=?", id)) {
            String title = switch (s(decision, "decision")) {
            case "APPROVE" -> "需求已受理";
            case "RETURN" -> "请补充服务需求";
            default -> "需求已被驳回";
            };
            preparationResult(id, org, "intake:" + n(decision, "version"), n(p, "customer_id"), "DEMAND_RESULT",
                    title, "APPROVE".equals(s(decision, "decision")) ? "" : s(decision, "note"), "preparation");
        }
        for (var b : rows(
                """
            select b.*,f.kind from expert_service_preparation_budget b left join expert_service_preparation_budget_fact f
            on b.preparation_id=f.preparation_id and b.budget_round=f.budget_round
            where b.preparation_id=? and b.decision in ('APPROVED','RETURNED')
            """,
                id)) {
            var recipients = new HashSet<Long>();
            recipients.add(n(b, "applicant_id"));
            recipients.add(n(p, "business_operator_id"));
            if (!"ADJUSTMENT".equals(s(b, "kind")))
                recipients.add(n(p, "customer_id"));
            String title = ("REVISION".equals(s(b, "kind")) ? "需求方预算修订"
                    : "ADJUSTMENT".equals(s(b, "kind")) ? "派单前预算调整" : "首次预算")
                    + (s(b, "decision").equals("APPROVED") ? "已批准" : "已退回");
            for (long recipient : recipients)
                preparationResult(id, org, "budget-result:" + n(b, "budget_round"), recipient,
                        "INITIAL_BUDGET_RESULT", title,
                        recipient == n(p, "customer_id") && "APPROVED".equals(s(b, "decision")) ? ""
                                : s(b, "review_note"),
                        "preparation");
        }
        for (var i : rows("select * from expert_service_preparation_invitation where preparation_id=?", id)) {
            if (i.get("replied_at") != null)
                preparationResult(id, org, "invitation-reply:" + s(i, "invitation_id"), n(p, "business_operator_id"),
                        "INVITATION_RESULT", "专家已" + (s(i, "reply_status").equals("ACCEPTED") ? "接受" : "拒绝") + "邀请",
                        account(n(i, "user_id")) + (s(i, "reply_note").isBlank() ? "" : "：" + s(i, "reply_note")),
                        "preparation");
            if (i.get("cancelled_at") != null)
                preparationResult(id, org, "invitation-cancel:" + s(i, "invitation_id"), n(i, "user_id"),
                        "INVITATION_RESULT", "服务邀请已取消", s(i, "cancel_note"), "invitations");
        }
    }

    private void preparationResult(String id, long org, String event, long user, String stage, String title,
            String note, String section) {
        String key = "PREPARATION:" + id + ":" + event;
        if (!exists(
                "select count(*) from expert_service_notice where event_key=? and user_id=? and notice_kind='RESULT'",
                key, user))
            store.db.update(
                    "insert into expert_service_notice(notice_id,event_key,organization_id,subject_type,subject_id,user_id,notice_kind,stage,record_id,title,description,section,created_time) values(?,?,?,'PREPARATION',?,?,'RESULT',?,?,?,?,?,?)",
                    UUID.randomUUID().toString(), key, org, id, user, stage, id, title, note, section, store.now());
    }

    private List<Action> preparationActions(String id, Map<String, Object> p) {
        String state = s(p, "status");
        long org = n(p, "organization_id"), round = n(p, "budget_round");
        var actions = new ArrayList<Action>();
        if ("INTAKE".equals(state) || "REVISION".equals(state)) {
            int version = store.db.queryForObject(
                    "select coalesce(max(version),0) from expert_service_demand_version where preparation_id=?",
                    Integer.class, id);
            if ("INTAKE".equals(state))
                add(actions, "intake:" + version, "DEMAND_INTAKE", id, "受理服务需求", "请核对服务内容和材料并登记受理决定。",
                        person(n(p, "business_operator_id"), "BUSINESS"), null, "preparation", "受理需求");
            else
                add(actions, "revise:" + version, "DEMAND_REVISION", id, "补充需求申请", "经办已退回需求，请按受理意见补充后重新提交。",
                        person(n(p, "customer_id"), "CUSTOMER"), null, "preparation", "补充需求");
        }
        if ("CREATED".equals(state) && !exists(
                "select count(*) from expert_service_preparation_staff where preparation_id=? and first_finance_id is not null and report_id is not null and credit_id is not null",
                id))
            add(actions, "staff-legacy", "STAFFING", id, "补指定本单办理人员", "请核对历史工单并指定财务、报告和信用人员。",
                    person(n(p, "business_operator_id"), "BUSINESS"), null, "preparation", "指定人员");
        if (Set.of("DRAFT", "RETURNED").contains(state))
            add(actions, "budget:" + round, "INITIAL_BUDGET", id, "申报首次预算", "正式安排前需取得批准预算。需求方或经办均可申报。",
                    List.of(new Owner(n(p, "customer_id"), "需求方", account(n(p, "customer_id"))),
                            new Owner(n(p, "business_operator_id"), "业务经办", account(n(p, "business_operator_id")))),
                    null, "preparation", "申报首次预算");
        if (state.equals("REVIEW")) {
            var excluded = ServicePreparationService.beneficiaries(p, new ServiceQuoteService(store.db));
            excluded.add(n(p, "applicant_id"));
            excluded.add(n(p, "business_operator_id"));
            excluded.add(n(p, "customer_id"));
            var owners = store.db
                    .queryForList(
                            """
                    select distinct u.user_id from sys_user u
                    join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id
                    where u.dept_id=? and u.status='0' and u.del_flag='0' and r.status='0' and r.del_flag='0' and r.role_key in ('service_finance','service_finance_senior')
                    """,
                            Long.class, org)
                    .stream().filter(u -> !excluded.contains(u)).map(u -> new Owner(u, "财务人员", account(u)))
                    .toList();
            String title = p.get("approved_budget") == null ? "审核首次预算" : "审核派单前预算调整";
            add(actions, "review:" + round, "INITIAL_BUDGET_REVIEW", id, title, "请核对申报依据和费用测算，再填写批复额度。", owners,
                    null, "preparation", title);
        }
        if (state.equals("APPROVED")) {
            var a = com.alibaba.fastjson2.JSON.parseObject(Objects.toString(p.get("arrangement"), "null"),
                    com.ruoyi.expert.domain.ServicePreparation.Arrangement.class);
            boolean accepted = new ServicePreparationInvitations(store.db).accepted(id, a);
            if (a != null && ServiceSchedule.expired(a.plannedEnd(), store.now())) {
                add(actions, "expired-arrangement:" + a.plannedEnd(), "PREPARE_ARRANGEMENT", id, "服务计划已过期，请调整时间",
                        "请调整服务计划时间并重新邀请专家，原回复记录保留。", person(n(p, "business_operator_id"), "BUSINESS"), null, "preparation",
                        "调整服务计划");
                return actions;
            }
            add(actions, "arrange:" + round + ":" + accepted, "PREPARE_ARRANGEMENT", id,
                    accepted ? "确认派单并建单" : "邀请专家并查看回复",
                    accepted ? "所有选定专家已接受，请确认派单。" : "专家本人签署并接受邀请后，经办可确认建单。",
                    person(n(p, "business_operator_id"), "BUSINESS"), null, "preparation", accepted ? "确认建单" : "查看邀请");
            for (var i : rows(
                    "select i.* from expert_service_preparation_invitation i where i.preparation_id=? and i.cancelled_at is null and i.reply_status='PENDING' and exists(select 1 from sys_user u join sys_user_role ur on ur.user_id=u.user_id join sys_role r on r.role_id=ur.role_id where u.user_id=i.user_id and u.dept_id=? and u.status='0' and u.del_flag='0' and r.role_key='expert' and r.status='0' and r.del_flag='0')",
                    id, org))
                add(actions, "invitation:" + s(i, "invitation_id"), "INVITATION_REPLY", s(i, "invitation_id"),
                        "请回复服务邀请", s(p, "source_ref") + "：请核对服务内容和时间，接受或说明拒绝原因。",
                        List.of(new Owner(n(i, "user_id"), "专家", account(n(i, "user_id")))), null, "invitations",
                        "查看邀请");
        }
        return actions;
    }

    public void sync(String type, String id, long org, List<Action> actions) {
        var keys = new HashSet<String>();
        for (var a : actions)
            for (var owner : a.owners()) {
                String base = type + ":" + id + ":" + a.key(),
                        pattern = base.replace("!", "!!").replace("_", "!_").replace("%", "!%") + "/episode/%";
                var episodes = rows(
                        "select event_key,state from expert_service_notice where user_id=? and notice_kind='ACTION' and (event_key=? or event_key like ? escape '!') order by created_time desc",
                        owner.userId(), base, pattern);
                var live = episodes.stream().filter(e -> s(e, "state").equals("OPEN")).findFirst();
                String event = live.isPresent() ? s(live.get(), "event_key")
                        : episodes.isEmpty() ? base : base + "/episode/" + episodes.size();
                keys.add(event + ":" + owner.userId());
                if (live.isEmpty())
                    store.db.update(
                            "insert into expert_service_notice(notice_id,event_key,organization_id,subject_type,subject_id,user_id,notice_kind,stage,record_id,title,description,section,button_label,due_time,created_time) values(?,?,?,?,?,?,'ACTION',?,?,?,?,?,?,?,?)",
                            UUID.randomUUID().toString(), event, org, type, id, owner.userId(), a.stage(),
                            a.recordId(), a.title(), a.description(), a.section(), a.button(), a.dueTime(),
                            store.now());
            }
        for (var old : rows(
                "select notice_id,event_key,user_id from expert_service_notice where subject_type=? and subject_id=? and notice_kind='ACTION' and state='OPEN'",
                type, id))
            if (!keys.contains(s(old, "event_key") + ":" + n(old, "user_id")))
                store.db.update(
                        "update expert_service_notice set state='CLOSED',closed_time=?,closed_reason='当前事项已办理、已取消或办理权限已变化，请以工单最新状态为准。' where notice_id=?",
                        store.now(), s(old, "notice_id"));
    }

    public void result(String order, String eventKey, long user, String title, String note, String section,
            String record) {
        var org = store.db.queryForObject("select organization_id from expert_service_order where order_id=?",
                Long.class, order);
        String key = "RESULT:" + order + ":" + eventKey;
        if (!exists(
                "select count(*) from expert_service_notice where event_key=? and user_id=? and notice_kind='RESULT'",
                key, user))
            store.db.update(
                    "insert into expert_service_notice(notice_id,event_key,organization_id,subject_type,subject_id,user_id,notice_kind,stage,record_id,title,description,section,created_time) values(?,?,?,'ORDER',?,?,'RESULT','RESULT',?,?,?,?,?)",
                    UUID.randomUUID().toString(), key, org, order, user, record, title, note == null ? "" : note,
                    section, store.now());
    }

    private void validateOpen(String type, String id, long user, List<Map<String, Object>> notices) {
        List<Action> current;
        if (type.equals("ORDER"))
            current = actions(id);
        else {
            var prep = rows("select * from expert_service_preparation where preparation_id=?", id);
            current = prep.isEmpty() ? List.of() : preparationActions(id, prep.getFirst());
        }
        var keys = new HashSet<String>();
        for (var action : current)
            if (action.owners().stream().anyMatch(owner -> owner.userId() == user))
                keys.add(type + ":" + id + ":" + action.key());
        for (var notice : notices)
            if (!keys.contains(s(notice, "event_key").replaceFirst("/episode/[0-9]+$", "")))
                store.db.update(
                        "update expert_service_notice set state='CLOSED',closed_time=?,closed_reason='当前事项已办理、已取消或办理权限已变化，请以工单最新状态为准。' where notice_id=? and user_id=? and state='OPEN'",
                        store.now(), s(notice, "notice_id"), user);
    }

    private String orderCursor = "", prepCursor = "";

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "${expert.service.notice-reconcile-delay-ms:60000}")
    public void reconcile() {
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(store.db.getDataSource()));
        var orders = store.db.queryForList(
                "select order_id from expert_service_order where execution_status not in ('ARCHIVED','TERMINATED_ARCHIVED') and order_id>? order by order_id limit 16",
                String.class, orderCursor);
        for (String id : orders) {
            orderCursor = id;
            tx.executeWithoutResult(status -> syncOrder(id));
        }
        if (orders.size() < 16)
            orderCursor = "";
        var preparations = store.db.queryForList(
                "select preparation_id from expert_service_preparation where (status in ('INTAKE','REVISION','DRAFT','RETURNED','REVIEW','APPROVED') or (status='CREATED' and not exists(select 1 from expert_service_preparation_staff s where s.preparation_id=expert_service_preparation.preparation_id and s.first_finance_id is not null and s.report_id is not null and s.credit_id is not null))) and preparation_id>? order by preparation_id limit 16",
                String.class, prepCursor);
        for (String id : preparations) {
            prepCursor = id;
            tx.executeWithoutResult(status -> syncPreparation(id));
        }
        if (preparations.size() < 16)
            prepCursor = "";
    }

    // A newly registered account can have a null department. Equality keeps its notice scope empty.
    private static final String NOTICE_SCOPE = """
         from expert_service_notice n
         left join expert_service_preparation p on n.subject_type='PREPARATION' and p.preparation_id=n.subject_id
         left join expert_service_order o on o.order_id=case when n.subject_type='ORDER' then n.subject_id else p.order_id end
         where n.user_id=? and n.organization_id=? and n.notice_kind in ('ACTION','RESULT')
           and (p.preparation_id is null or
                (p.order_id is null or p.business_operator_id=n.user_id or n.section='invitations')
                and (p.customer_id<>n.user_id or p.business_operator_id=n.user_id or
                     n.stage in ('DEMAND_RESULT','DEMAND_REVISION','INITIAL_BUDGET') or
                     n.stage='INITIAL_BUDGET_RESULT' and n.title not like '派单前预算调整%'))
           and (n.subject_type<>'ORDER' or
                not exists(select 1 from expert_service_member m where m.order_id=n.subject_id and m.user_id=n.user_id
                           and m.responsibility='CUSTOMER' and m.member_status='ACTIVE') or
                exists(select 1 from expert_service_member m where m.order_id=n.subject_id and m.user_id=n.user_id
                       and m.responsibility<>'CUSTOMER' and m.member_status='ACTIVE') or
                n.section='feedback' and n.stage='RESULT_CONFIRM' and o.report_status in ('APPROVED','ARCHIVED'))
        """;

    @Transactional(readOnly = true)
    public Map<String, Long> counts(long user, Long org) {
        return store.db.queryForObject("""
            select count(case when n.is_read=0 and n.state='OPEN' then 1 end),
                   count(case when n.notice_kind='ACTION' and n.state='OPEN' then 1 end),
                   count(case when n.notice_kind='RESULT' then 1 end),
                   count(case when n.notice_kind='ACTION' and n.state<>'OPEN' then 1 end)
            """ + NOTICE_SCOPE, (r, index) -> Map.of("unreadCount", r.getLong(1), "pendingCount", r.getLong(2),
                "resultCount", r.getLong(3), "doneCount", r.getLong(4)), user, org);
    }

    @Transactional
    public Map<String, Object> list(long user, Long org, String category, int page, int size) {
        record Subject(String type, String id) {
        }
        var open = rows("select n.subject_type,n.subject_id,n.notice_id,n.event_key" + NOTICE_SCOPE
                + " and n.notice_kind='ACTION' and n.state='OPEN'", user, org);
        open.stream()
                .collect(java.util.stream.Collectors
                        .groupingBy(row -> new Subject(s(row, "subject_type"), s(row, "subject_id"))))
                .forEach((subject, notices) -> validateOpen(subject.type(), subject.id(), user, notices));
        String filter = switch (category == null ? "todo" : category) {
        case "results" -> " and n.notice_kind='RESULT'";
        case "done" -> " and n.notice_kind='ACTION' and n.state<>'OPEN'";
        default -> " and n.notice_kind='ACTION' and n.state='OPEN'";
        };
        var counts = counts(user, org);
        long total = counts.get(switch (category == null ? "todo" : category) {
        case "results" -> "resultCount";
        case "done" -> "doneCount";
        default -> "pendingCount";
        });
        int limit = Math.max(1, Math.min(size, 50)), offset = (Math.max(1, page) - 1) * limit;
        var items = store.db.query(
                "select n.*,o.work_order_no,p.order_id as prepared_order,p.customer_id as demand_owner"
                        + NOTICE_SCOPE + filter + " order by n.created_time desc,n.notice_id limit ? offset ?",
                (r, k) -> {
                    var m = new LinkedHashMap<String, Object>();
                    m.put("todoId", r.getString("notice_id"));
                    m.put("orderId",
                            r.getString("subject_type").equals("ORDER") ? r.getString("subject_id") : null);
                    m.put("preparationId",
                            r.getString("subject_type").equals("PREPARATION") ? r.getString("subject_id") : null);
                    m.put("workOrderNo", r.getString("work_order_no"));
                    for (String col : List.of("title", "description", "section", "stage"))
                        m.put(col, r.getString(col));
                    if (r.getString("prepared_order") != null && !"invitations".equals(r.getString("section"))) {
                        m.put("orderId", r.getString("prepared_order"));
                        m.put("preparationId", null);
                        m.put("section", "preparation");
                    }
                    if (r.getLong("demand_owner") == user
                            && Set.of("需求已受理", "首次预算已批准").contains(r.getString("title")))
                        m.put("description", "");
                    m.put("recordId", r.getString("record_id"));
                    m.put("createdTime", r.getTimestamp("created_time").toLocalDateTime());
                    m.put("read", r.getBoolean("is_read"));
                    m.put("done", !r.getString("state").equals("OPEN"));
                    m.put("kind", r.getString("notice_kind"));
                    m.put("closedReason", r.getString("closed_reason"));
                    return m;
                }, user, org, limit, offset);
        var result = new LinkedHashMap<String, Object>(counts);
        result.put("items", items);
        result.put("total", total);
        result.put("page", Math.max(1, page));
        result.put("pageSize", limit);
        return result;
    }

    @Transactional
    public Map<String, Object> read(String id, long user, Long org) {
        var rows = rows("select n.*,p.order_id as prepared_order" + NOTICE_SCOPE + " and n.notice_id=?", user, org,
                id);
        if (rows.isEmpty())
            throw new ServiceException("没有此私有提醒", 403);
        var notice = rows.getFirst();
        if (s(notice, "notice_kind").equals("ACTION") && s(notice, "state").equals("OPEN"))
            validateOpen(s(notice, "subject_type"), s(notice, "subject_id"), user, List.of(notice));
        store.db.update("update expert_service_notice set is_read=1 where notice_id=?", id);
        var latest = rows("select state,closed_reason from expert_service_notice where notice_id=?", id).getFirst();
        var result = new LinkedHashMap<String, Object>();
        result.put("active", s(latest, "state").equals("OPEN"));
        result.put("message", s(latest, "closed_reason"));
        if (notice.get("prepared_order") != null && !"invitations".equals(s(notice, "section"))) {
            result.put("orderId", s(notice, "prepared_order"));
            result.put("section", "preparation");
        }
        return result;
    }
}
