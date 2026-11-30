package com.ruoyi.expert.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceWorkflow.*;

@Service
public class WorkflowProjectionService {
    private final WorkflowStore store;
    private final ServiceTaskService tasks;
    private final WorkflowIssueService issues;
    private final ServiceOperator operator;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    WorkflowNotificationService notices;

    public WorkflowProjectionService(WorkflowStore store, ServiceTaskService tasks, WorkflowIssueService issues,
            ServiceOperator operator) {
        this.store = store;
        this.tasks = tasks;
        this.issues = issues;
        this.operator = operator;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> workflow(String order) {
        var t = tasks.getOverview(order);
        if (t.isCustomerResultOnly())
            throw new ServiceException("服务结果请在需求方结果页面查看", 403);
        var visible = t.getVisibleSections();
        var mine = t.isSettlementOnly() ? List.<Issue>of() : issues.issues(t);
        var exec = t.getExecutionStatus();
        boolean archived = Set.of("ARCHIVED", "TERMINATED_ARCHIVED").contains(exec),
                terminated = store.terminated(order);
        boolean completed = "COMPLETED".equals(exec) || "ARCHIVED".equals(exec);
        boolean manages = tasks.hasDuty(t, "BUSINESS");
        var blockers = !archived && manages ? tasks.archiveBlockers(t) : List.<String>of();
        boolean readyToArchive = !archived && manages && blockers.isEmpty();
        boolean open = mine.stream()
                .anyMatch(i -> Set
                        .of("PENDING", "PAUSED", "CONTACTED", "REPLACING", "RESUME_PENDING", "AWAITING_ADJUSTMENT")
                        .contains(i.status()));
        boolean paused = mine.stream().anyMatch(i -> Set.of("PAUSED", "RESUME_PENDING").contains(i.status()));
        var stages = new ArrayList<Stage>();
        boolean planned = !t.isSettlementOnly() && store.exists(
                "select count(*) from expert_service_node_plan where order_id=? and plan_status='CONFIRMED'", order);
        if (!t.isSettlementOnly()) {
            stage(stages, visible, "intake", "接收安排／建立工单", "DONE", "业务经办", "已接收生效安排", "execution");
            stage(stages, visible, "plan", "专家确定节点计划", planned ? "DONE" : terminated ? "SKIPPED" : "ACTIVE",
                    "牵头或唯一专家", planned ? "执行节点计划已定稿" : "待选择本单节点、负责人和期限", "execution");
            int total = store.db.queryForObject(
                    "select count(distinct user_id) from expert_service_member where order_id=? and member_status='ACTIVE' and responsibility in ('LEAD_EXPERT','COLLABORATOR')",
                    Integer.class, order);
            int confirmed = store.db.queryForObject(
                    "select count(distinct user_id) from expert_service_member where order_id=? and member_status='ACTIVE' and responsibility in ('LEAD_EXPERT','COLLABORATOR') and confirmed_time is not null",
                    Integer.class, order);
            stage(stages, visible, "confirmation", "专家启动",
                    confirmed == total && total > 0 ? "DONE" : terminated ? "TERMINATED" : !planned ? "WAITING" : "ACTIVE",
                    confirmed == total ? "已启动专家" : "待启动专家", "已启动 " + confirmed + " / " + total + " 位专家",
                    "execution");
            var unfinished = store.db.queryForList(
                    "select distinct m.user_id from expert_service_member m where m.order_id=? and m.member_status='ACTIVE' and m.responsibility in ('LEAD_EXPERT','COLLABORATOR') and (m.confirmed_time is null or exists(select 1 from expert_service_node n where n.order_id=m.order_id and n.responsible_user_id=m.user_id and n.node_status not in ('COMPLETED','CANCELLED')))",
                    Long.class, order);
            String executionDesc = "已完成 " + Math.max(0, total - unfinished.size()) + " / " + total + " 位专家";
            if (!unfinished.isEmpty())
                executionDesc += "；待完成："
                        + unfinished.stream().map(u -> notices == null ? "账号 " + u : notices.account(u))
                                .collect(java.util.stream.Collectors.joining("、"));
            stage(stages, visible, "execution", "服务执行",
                    terminated ? "TERMINATED"
                            : completed ? "DONE" : paused ? "PAUSED" : open ? "ATTENTION" : confirmed == 0 ? "WAITING" : "ACTIVE",
                    "责任专家", terminated ? "执行已终止" : paused ? "部分节点暂停；" + executionDesc : executionDesc, "execution");
            stage(stages, visible, "coordination", "异常协调", open ? "ATTENTION" : mine.isEmpty() ? "WAITING" : "DONE",
                    "业务经办", open ? "核实申请与节点提醒" : "暂无待处理异常", "coordination");
            String reportStatus = Objects.toString(t.getReportStatus(), "");
            String report = switch (reportStatus) {
            case "NOT_SUBMITTED" -> terminated ? "SKIPPED" : completed ? "ACTIVE" : "WAITING";
            case "APPROVED", "ARCHIVED" -> "DONE";
            case "RETURNED" -> "ATTENTION";
            default -> "ACTIVE";
            };
            stage(stages, visible, "report", "服务报告", report, "SUBMITTED".equals(reportStatus) ? "报告审核人员" : "责任专家",
                    switch (reportStatus) {
                    case "APPROVED", "ARCHIVED" -> "正式报告已通过";
                    case "SUBMITTED" -> "专家已提交，等待审核";
                    case "RETURNED" -> "报告已退回，等待作者修改";
                    default -> "等待专家提交报告";
                    }, "report");
        }
        String expenseStatus = Objects.toString(t.getExpenseStatus(), "");
        String fee = switch (expenseStatus) {
        case "RECONCILED" -> "DONE";
        case "DISPUTED", "REJECTED" -> "ATTENTION";
        case "NOT_APPLIED" -> "WAITING";
        default -> "ACTIVE";
        };
        boolean pendingBudget = visible.contains("finance") && tasks.hasDuty(t, "BUSINESS", "FINANCE_REVIEWER")
                && store.exists("select count(*) from expert_service_budget where order_id=? and status='PENDING'",
                        order);
        if ((terminated || t.isSettlementOnly() || completed && tasks.reportReady(t)) && "WAITING".equals(fee))
            fee = "ACTIVE";
        if (visible.contains("finance") && tasks.hasDuty(t, "BUSINESS", "FINANCE_REVIEWER")) {
            var approved = store.db.queryForObject(
                    "select approved_budget from expert_service_order where order_id=?", java.math.BigDecimal.class,
                    order);
            String budgetDesc = pendingBudget ? "预算调整待审核；仍按原批准额度 " + approved + " 元执行" : "预算已批准 " + approved + " 元";
            if (!store.exists("select count(*) from expert_service_preparation where order_id=?", order))
                budgetDesc += "；旧工单未关联准备记录，首次预算依据待核对";
            stage(stages, visible, "budget", "服务预算", pendingBudget ? "ACTIVE" : "DONE",
                    pendingBudget ? "独立财务人员" : "业务经办", budgetDesc, "finance");
        }
        if (Set.of("PENDING", "PRECHECKED").contains(expenseStatus)
                && store.exists(
                        "select count(*) from expert_service_expense where order_id=? and status=? and waiver=1",
                        order, expenseStatus)
                && !store.exists(
                        "select count(*) from expert_service_expense where order_id=? and status=? and waiver=0",
                        order, expenseStatus)) {
            expenseStatus = "WAIVER_CONFIRMATION";
        }
        String feeDescription = switch (expenseStatus) {
        case "WAIVER_CONFIRMATION" -> "待专家本人核对原无费用记录";
        case "RECONCILED" -> "全部任职费用已结清";
        case "PENDING" -> "费用待初审";
        case "PRECHECKED" -> "待高级财务独立复审";
        case "APPROVED" -> "复审已通过，等待财务系统回执";
        case "PAYABLE" -> "等待财务系统回执";
        case "PART_PAID" -> "部分到账，等待后续回执";
        case "PAID" -> "等待财务系统完成对账";
        case "DISPUTED" -> "到账差异待财务系统处理";
        case "REJECTED" -> "费用已退回，待修改重报";
        default -> terminated || t.isSettlementOnly() ? "待按实际服务办理任职结算"
                : completed && tasks.reportReady(t) ? "已达到申报条件，待申报费用" : "尚未达到申报条件：需履约完成并且正式报告通过";
        };
        stage(stages, visible, "expense", "费用结算与对账", fee, "费用办理人", feeDescription, "finance");
        if (!t.isSettlementOnly()) {
            var resultDecisions = store.db.queryForList(
                    "select decision from expert_service_result_decision where order_id=? order by decision_id desc limit 1",
                    String.class, order);
            String resultState = resultDecisions.isEmpty() ? "" : resultDecisions.getFirst();
            if (tasks.hasDuty(t, "CUSTOMER", "BUSINESS"))
                stage(stages, visible, "result", "服务结果确认",
                    resultState.equals("CONFIRMED") ? "DONE"
                            : tasks.reportReady(t) ? "ACTIVE" : terminated ? "SKIPPED" : "WAITING",
                    "需求方",
                    resultState.equals("CONFIRMED") ? "需求方已确认服务结果"
                            : resultState.equals("RETURNED") ? "需求方已退回结果，等待经办核实"
                                    : tasks.reportReady(t) ? "正式报告已通过，待需求方确认" : "等待正式报告通过",
                    "feedback");
            stage(stages, visible, "evaluation", "服务评价",
                    "REVIEWED".equals(t.getEvaluationStatus()) ? "DONE"
                            : tasks.reportReady(t) ? "ACTIVE" : terminated ? "SKIPPED" : "WAITING",
                    "适用评价人员", "REVIEWED".equals(t.getEvaluationStatus()) ? "必需评价已完成"
                            : tasks.reportReady(t) ? "可以填写评价，无需等待费用支付" : "等待正式报告通过；已有评价和申诉继续办理",
                    "feedback");
            stage(stages, visible, "archive", "工单归档", archived ? "DONE" : readyToArchive ? "ACTIVE" : "WAITING",
                    "业务经办", archived ? "已归档" : readyToArchive ? "前置事项已完成，请确认归档" : "等待归档前置事项完成", "history");
        }
        var timeline = t.getTimeline();
        if (!tasks.hasDuty(t, "BUSINESS")) {
            timeline = new ArrayList<>();
            long user = operator.userId();
            if (!t.isSettlementOnly()) {
                timeline.addAll(
                        events("""
                    select timeline_id,'EXECUTION',event_type,event_summary,operator_name,event_time from expert_service_timeline
                    where order_id=? and operator_user_id=? and stage_code='EXECUTION' and event_type in ('EXPERT_CONFIRMED','NODE_PROGRESS_UPDATED','DOCUMENT_UPLOADED')
                    """,
                                order, user));
                if (tasks.hasDuty(t, "REPORT_REVIEWER", "LEAD_EXPERT") && visible.contains("report"))
                    timeline.addAll(
                            events("""
                    select e.sequence_id,'REPORT',e.report_status,concat('报告',case e.report_status when 'SUBMITTED' then '已提交' when 'RETURNED' then '已退回' when 'APPROVED' then '已通过' else '状态已登记' end,'，成果版本已留存'),coalesce(cast(case when e.source_name is not null then e.operator_id end as char),'历史来源待核对'),e.received_time from expert_service_report_event e where e.order_id=?
                    """,
                                    order));
                if (visible.contains("feedback"))
                    timeline.addAll(
                            events("""
                    select e.event_id,'FEEDBACK',e.kind,e.grounds,cast(e.actor as char),e.created_time from expert_service_credit_entry e join expert_service_evaluation f on f.rating_id=e.rating_id
                    where f.order_id=? and (?=1 or f.evaluator=? or (f.target_user=? and f.rating_status not in ('PENDING','REJECTED')))
                    """,
                                    order, tasks.hasDuty(t, "CREDIT_MANAGER") ? 1 : 0, user, user));
            }
            if (visible.contains("finance"))
                timeline.addAll(
                        events("""
                select e.event_id,'FINANCE',e.event_type,e.note,cast(e.operator_id as char),e.event_time from expert_service_expense_event e
                join expert_service_expense c on c.claim_id=e.claim_id where c.order_id=? and (?=1 or c.applicant=? or c.beneficiary=?)
                """,
                                order, tasks.hasDuty(t, "FINANCE_REVIEWER") ? 1 : 0, user, user));

        }
        timeline = new ArrayList<>(timeline);
        boolean business = tasks.hasDuty(t, "BUSINESS");
        if (!t.isSettlementOnly() && (business || tasks.hasDuty(t, "LEAD_EXPERT", "COLLABORATOR"))) {
            String where = " from expert_service_preparation_invitation i join expert_service_preparation p on p.preparation_id=i.preparation_id where p.order_id=? and (?=1 or i.user_id=?)";
            timeline.addAll(events(
                    "select concat(i.invitation_id,'-sent'),'INTAKE','INVITATION_SENT',concat('邀请专家 ',i.user_id),cast(i.invited_by as char),i.invited_at"
                            + where,
                    order, business ? 1 : 0, operator.userId()));
            timeline.addAll(events(
                    "select concat(i.invitation_id,'-reply'),'INTAKE',concat('INVITATION_',i.reply_status),coalesce(i.reply_note,''),cast(i.user_id as char),i.replied_at"
                            + where + " and i.replied_at is not null",
                    order, business ? 1 : 0, operator.userId()));
            timeline.addAll(events(
                    "select concat(i.invitation_id,'-cancel'),'INTAKE','INVITATION_CANCELLED',i.cancel_note,cast(i.cancelled_by as char),i.cancelled_at"
                            + where + " and i.cancelled_at is not null",
                    order, business ? 1 : 0, operator.userId()));
        }
        for (var i : mine)
            for (var e : i.events()) {
                if (business && Set.of("CONTINUE", "RESUME", "ADJUST", "PAUSE", "REPLACE", "TERMINATE", "HANDOVER",
                        "ARRANGEMENT_EFFECTIVE", "RESCIND_WITHDRAWAL", "REJECT_WITHDRAWAL", "DEADLINE_CHANGED")
                        .contains(e.eventType()))
                    continue;
                timeline.add(Map.of("timelineId", "ISSUE-" + e.eventId(), "stageCode", "COORDINATION", "eventType",
                        e.eventType(), "eventSummary", e.note(), "operatorName", e.operatorName(), "eventTime",
                        e.eventTime()));
            }
        timeline.sort((a, b) -> String.valueOf(b.get("eventTime")).compareTo(String.valueOf(a.get("eventTime"))));
        var result = new LinkedHashMap<String, Object>();
        result.put("stages", stages);
        result.put("archiveBlockers", blockers);
        if (manages && t.getPreparationId() != null) {
            String preparation = t.getPreparationId();
            result.put("intakeMilestones", store.db.queryForList("""
                    select label, happened from (
                        select concat('需求第 ',version,' 版受理') label, reviewed_at happened
                        from expert_service_demand_version where preparation_id=? and decision='APPROVE'
                        union all
                        select concat('建单前预算第 ',budget_round,' 轮获批'), review_time
                        from expert_service_budget where preparation_id=? and kind='INITIAL' and status='APPROVED'
                        union all
                        select concat('专家 ',e.user_id,' 签署邀请协议'), e.signed_at
                        from expert_service_invite_evidence e join expert_service_invitation i on i.invitation_id=e.invitation_id
                        where i.preparation_id=? and e.signed_at is not null
                    ) milestones where happened is not null order by happened,label
                    """, preparation, preparation, preparation));
        }
        if (!t.isSettlementOnly()) {
            result.put("templates", store.db.query("""
                    select n.node_code,n.node_name,n.required_step from expert_service_node_template n
                    join expert_service_node_plan p on p.template_version=n.template_version
                    where p.order_id=? and (p.plan_status<>'CONFIRMED' or exists (
                        select 1 from expert_service_node x where x.order_id=p.order_id
                        and x.node_code=n.node_code and x.node_status<>'CANCELLED')) order by n.step_no
                    """, (r,i) -> new ServiceNodePlan.Template(r.getString(1),r.getString(2),r.getBoolean(3)), order));
        }
        result.put("timeline", readableHistory(timeline));
        result.put("issues", mine);
        result.put("currentActions",
                notices == null ? List.of()
                        : notices.current(order, operator.userId(), t.isSettlementOnly()).stream()
                                .filter(action -> visible.contains(action.section())).toList());
        String next = archived ? "已归档"
                : open ? "核实或回复异常事项"
                        : t.isSettlementOnly() || terminated ? "办理任职批次结算"
                                : stages.stream()
                                        .filter(s -> s.actionable()
                                                && Set.of("ACTIVE", "ATTENTION").contains(s.status()))
                                        .map(Stage::description).findFirst().orElse("查看本人办理阶段");
        if (!archived) {
            if (!terminated && planned && tasks.hasDuty(t, "LEAD_EXPERT", "COLLABORATOR")
                    && t.getMembers().stream()
                            .anyMatch(m -> Objects.equals(m.getUserId(), operator.userId())
                                    && m.getExpertId() != null && "ACTIVE".equals(m.getMemberStatus())
                                    && m.getConfirmedTime() == null))
                next = "请确认本人任务";
            if (open && tasks.hasDuty(t, "BUSINESS"))
                next = "请核实异常、登记联系并决定处理方式";
            if (pendingBudget && tasks.hasDuty(t, "FINANCE_REVIEWER"))
                next = "请审核待审预算";
            if (tasks.hasDuty(t, "REPORT_REVIEWER") && "SUBMITTED".equals(t.getReportStatus()))
                next = "请审核已提交的报告";
            if (tasks.hasDuty(t, "CUSTOMER") && tasks.reportReady(t) && !terminated)
                next = "请办理服务结果确认或评价";
            if (tasks.hasDuty(t, "CREDIT_MANAGER") && visible.contains("feedback"))
                next = "请查看待审评价及申诉";
            if (t.isSettlementOnly())
                next = "请查看本人任职批次并办理费用申报";
            if (tasks.hasDuty(t, "FINANCE_REVIEWER")
                    && Set.of("DISPUTED", "PRECHECKED", "PENDING", "APPROVED", "PAID").contains(expenseStatus))
                next = switch (t.getExpenseStatus()) {
                case "PENDING" -> "请由独立财务人员初审费用";
                case "PRECHECKED" -> "待高级财务独立复审";
                case "APPROVED" -> "等待财务系统回传到账结果";
                default -> "查看财务系统回执";
                };
        }
        if (readyToArchive)
            next = "请由业务经办确认归档";
        result.put("nextAction", next);
        result.put("settlementOnly", t.isSettlementOnly());
        var termination = store.db.query("select * from expert_service_termination where order_id=?",
                (r, k) -> Map.of("note", r.getString("note"), "materialDisposition",
                        r.getString("material_disposition"), "eventTime",
                        WorkflowIssueService.time(r, "event_time"), "operatorName", r.getString("operator_name")),
                order);
        result.put("termination",
                termination.isEmpty() ? null
                        : tasks.hasDuty(t, "BUSINESS") ? termination.getFirst()
                                : Map.of("eventTime", termination.getFirst().get("eventTime")));
        return result;
    }

    private List<Map<String, Object>> events(String sql, Object... args) {
        return store.db.query(sql,
                (r, k) -> Map.<String, Object>of("timelineId", r.getString(2) + "-" + r.getString(1), "stageCode",
                        r.getString(2), "eventType", r.getString(3), "eventSummary",
                        Objects.toString(r.getString(4), ""), "operatorName", Objects.toString(r.getString(5), ""),
                        "eventTime", r.getTimestamp(6).toLocalDateTime()),
                args);
    }

    private void stage(List<Stage> stages, List<String> visible, String key, String title, String status,
            String actor, String desc, String section) {
        if (visible.contains(section))
            stages.add(new Stage(key, title, status, actor, desc, section, true));
    }

    private List<Map<String, Object>> readableHistory(List<Map<String, Object>> timeline) {
        var unique = new LinkedHashMap<String, Map<String, Object>>();
        for (var e : timeline) {
            var row = new LinkedHashMap<>(e);
            String actor = Objects.toString(e.get("operatorName"), "");
            if (actor.equals("0"))
                actor = "系统";
            else if (actor.matches("[0-9]+") && notices != null)
                actor = notices.account(Long.parseLong(actor));
            if (actor.isBlank())
                actor = "历史记录（办理人待核对）";
            if (Set.of("SYSTEM", "system", "系统", "SCAN", "报告系统", "安排服务").contains(actor))
                actor = "系统";
            String type = Objects.toString(e.get("eventType"), "");
            if ("FINANCE".equals(e.get("stageCode")) && !type.startsWith("BUDGET_") && !type.startsWith("EXPENSE_"))
                type = "EXPENSE_" + type;
            String businessType = type.startsWith("ISSUE_") ? type.substring(6) : type;
            String action = switch (businessType) {
            case "ASSIGNMENT_RECEIVED" -> "建立了服务工单";
            case "EXPERT_CONFIRMED" -> "确认并启动了本人任务";
            case "INVITATION_SENT" -> "发送了服务邀请";
            case "INVITATION_ACCEPTED" -> "接受了服务邀请";
            case "INVITATION_DECLINED" -> "拒绝了服务邀请";
            case "INVITATION_CANCELLED" -> "取消了服务邀请";
            case "NODE_PROGRESS_UPDATED" -> "更新了节点进度";
            case "DOCUMENT_UPLOADED" -> "提交了文件";
            case "APPLIED" -> "提交了异常申请";
            case "CONTACTED" -> "记录了联系与核实结果";
            case "REPLIED" -> "补充了回复";
            case "REPLACE" -> "同意退出并发起重新安排";
            case "REJECT_WITHDRAWAL" -> "未批准本次退出申请";
            case "RESCIND_WITHDRAWAL" -> "明确撤销退出决定并恢复原专家服务";
            case "REPLACEMENT_INVITED" -> "发出了接续邀请";
            case "REPLACEMENT_ACCEPTED" -> "接受了接续邀请";
            case "REPLACEMENT_DECLINED" -> "拒绝了接续邀请";
            case "REPLACEMENT_EXPIRED" -> "接续邀请已过期";
            case "ARRANGEMENT_RECEIVED" -> "收到了正式安排回执";
            case "HANDOVER", "HANDOFF_CONFIRMED" -> "确认了接续交接";
            case "ADJUST", "DEADLINE_CHANGED" -> "调整了执行期限";
            case "ADJUST_REQUESTED" -> "提交了正式安排变更";
            case "PAUSE" -> "暂停了相关节点";
            case "RESUME", "CONTINUE" -> "确认继续服务";
            case "TERMINATE" -> "终止了服务执行";
            case "BUDGET_REQUESTED" -> "申报了预算调整";
            case "BUDGET_APPROVED" -> "批准了预算调整";
            case "BUDGET_REJECTED" -> "退回了预算调整";
            case "EXPENSE_RECEIPT_CREDIT", "EXPENSE_RECEIPT_FINAL_CREDIT" -> "回传了实际到账流水";
            case "EXPENSE_RECEIPT_REVERSAL" -> "回传了冲正流水";
            case "EXPENSE_RECEIPT_FAILURE" -> "回传了支付失败记录";
            case "EXPENSE_PENDING" -> "提交了任职费用申报";
            case "EXPENSE_PRECHECKED" -> "完成了费用初审";
            case "EXPENSE_APPROVED" -> "完成了费用复核";
            case "EXPENSE_REJECTED" -> "退回了费用申报";
            case "EXPENSE_PAYABLE" -> "完成支付前清单核对";
            case "EXPENSE_PART_PAID" -> "登记了部分支付";
            case "EXPENSE_PAID" -> "登记了全部支付";
            case "EXPENSE_PAYMENT_FAILED" -> "登记了支付失败，已付金额未增加";
            case "EXPENSE_DISPUTED" -> "记录了回单差额";
            case "EXPENSE_RECONCILED" -> "核对回单并完成结清";
            case "EXPENSE_WAIVED" -> "确认了本次任职无费用";
            case "RESULT_CONFIRMED" -> "确认了服务结果";
            case "RESULT_RETURNED" -> "退回了服务结果";
            case "RESULT_EXPLAINED" -> "补充了结果说明";
            case "RESULT_CORRECTION_REQUESTED" -> "请求更正报告";
            case "EVALUATION_NOT_APPLICABLE" -> "登记了评价不适用原因";
            case "ORDER_ARCHIVED", "TERMINATED_ARCHIVED" -> "完成了工单归档";
            default -> "REPORT".equals(e.get("stageCode")) ? switch (type) {
            case "SUBMITTED" -> "提交了报告版本";
            case "RETURNED" -> "退回了报告版本";
            case "APPROVED" -> "通过了报告复核";
            default -> "同步了报告状态";
            } : "登记了办理结果";
            };
            String role = Set
                    .of("REPLACE", "REJECT_WITHDRAWAL", "RESCIND_WITHDRAWAL", "CONTACTED", "ADJUST",
                            "DEADLINE_CHANGED", "ADJUST_REQUESTED", "PAUSE", "RESUME", "CONTINUE", "TERMINATE",
                            "ASSIGNMENT_RECEIVED", "ORDER_ARCHIVED", "TERMINATED_ARCHIVED")
                    .contains(businessType)
                            ? "业务经办 "
                            : Set.of("APPLIED", "REPLIED", "EXPERT_CONFIRMED", "NODE_PROGRESS_UPDATED")
                                    .contains(type)
                                            ? "专家 "
                                            : Set.of("RESULT_CONFIRMED", "RESULT_RETURNED").contains(type) ? "需求方 "
                                                    : type.startsWith("BUDGET_")
                                                            ? (type.equals("BUDGET_REQUESTED") ? "预算申报人 " : "财务人员 ")
                                                            : type.startsWith("EXPENSE_")
                                                                    ? (type.equals("EXPENSE_PENDING") ? "费用申报人 "
                                                                            : "财务人员 ")
                                                                    : "";
            if (type.equals("EXPENSE_WAIVED"))
                role = "";
            row.put("title", (actor.equals("系统") || actor.contains("待核对") ? "" : role) + actor + " " + action);
            row.put("operatorName", actor);
            row.put("detail", Set.of("NODE_PROGRESS_UPDATED", "DOCUMENT_UPLOADED").contains(type));
            if (Boolean.TRUE.equals(row.get("detail"))) {
                String summary = Objects.toString(e.get("eventSummary"), "");
                int end = summary.indexOf('】');
                if (summary.startsWith("【") && end > 1) {
                    row.put("detailGroup", summary.substring(1, end));
                    row.put("eventSummary", summary.substring(end + 1));
                } else if (type.equals("NODE_PROGRESS_UPDATED") && summary.matches("^.+ \\d{1,3}% .*$")) {
                    row.put("detailGroup", "节点：" + summary.replaceFirst(" \\d{1,3}% .*", ""));
                } else
                    row.put("detailGroup", "历史明细（未记录所属节点）");
            }
            String key = Objects.toString(e.get("timelineId"),
                    e.get("stageCode") + ":" + e.get("eventTime") + ":" + type);
            row.put("eventKey", key);
            unique.putIfAbsent(key, row);
        }
        return new ArrayList<>(unique.values());
    }

    public Map<String, Object> todos(String category, int page, int size) {
        return notices.list(operator.userId(), operator.organizationId(), category, page, size);
    }

    public Map<String, Long> todoCounts() {
        return notices.counts(operator.userId(), operator.organizationId());
    }

    public Map<String, Object> readState(String id) {
        return notices.read(id, operator.userId(), operator.organizationId());
    }
}
