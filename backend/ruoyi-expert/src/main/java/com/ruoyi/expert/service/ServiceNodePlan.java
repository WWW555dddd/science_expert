package com.ruoyi.expert.service;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.*;
import com.ruoyi.expert.mapper.ServiceTaskMapper;

@Service
public class ServiceNodePlan {
    static final String VERSION = "EXECUTION-1";

    public record Template(String code, String name, boolean required) {
    }

    public record Submission(String templateVersion, List<ServiceTaskRequests.Node> nodes) {
    }

    public record Cancellation(String reason) {
    }

    private final ServiceTaskService tasks;
    private final ServiceTaskMapper mapper;
    private final WorkflowStore store;
    private final ServiceOperator actor;

    public ServiceNodePlan(ServiceTaskService tasks, ServiceTaskMapper mapper, WorkflowStore store,
            ServiceOperator actor) {
        this.tasks = tasks;
        this.mapper = mapper;
        this.store = store;
        this.actor = actor;
    }

    static boolean planner(ServiceTask task, Long user) {
        var experts = task.getMembers().stream().filter(m -> "ACTIVE".equals(m.getMemberStatus())
                && Set.of("LEAD_EXPERT", "COLLABORATOR").contains(m.getResponsibility())).toList();
        return experts.stream().anyMatch(m -> user.equals(m.getUserId())
                && (experts.size() == 1 || "LEAD_EXPERT".equals(m.getResponsibility())));
    }

    private Map<String, Object> state(String order) {
        var rows = store.db.queryForList("select * from expert_service_node_plan where order_id=?", order);
        if (rows.isEmpty())
            throw new ServiceException("工单缺少执行计划");
        return rows.getFirst();
    }

    private List<Template> steps(Map<String, Object> plan) {
        var steps = store.db.query("""
                select node_code,node_name,required_step from expert_service_node_template
                where template_version=? order by step_no
                """, (row, index) -> new Template(row.getString(1), row.getString(2), row.getBoolean(3)),
                plan.get("template_version"));
        if (steps.isEmpty()) {
            throw new ServiceException("该工单锁定的执行模板缺少步骤，请核对模板版本");
        }
        return steps;
    }

    public Map<String, Object> view(String order) {
        var task = tasks.requireSection(order, "execution");
        var plan = state(order);
        long user = actor.userId();
        boolean ownsPlan = planner(task, user);
        boolean full = ownsPlan || tasks.hasDuty(task, "BUSINESS");
        var selected = JSON.parseArray(Objects.toString(plan.get("selected_nodes"), "[]"), ServiceTaskRequests.Node.class);
        var draft = selected.stream().filter(n -> full || Objects.equals(n.getResponsibleUserId(), user)
                || n.getParticipantUserIds().contains(user)).toList();
        return Map.of("status", plan.get("plan_status"), "templateVersion",
                plan.getOrDefault("template_version", VERSION), "templates", steps(plan),
                "draft", draft,
                "fullDetails", full,
                "selectedCodes", task.getNodes().stream().map(ServiceTaskNode::getNodeCode).toList(),
                "canPlan", ownsPlan && Set.of("WAIT_CONFIRM", "IN_PROGRESS").contains(task.getExecutionStatus())
                        && !tasks.awaitingHandoff(task, user),
                "cancellations",
                full ? store.db.queryForList(
                        "select node_code,cancel_reason as reason,cancelled_at,cancelled_by as operator_id from expert_service_node where order_id=? and cancelled_at is not null order by cancelled_at",
                        order) : List.of());
    }

    private ServiceTask lock(String order) {
        mapper.lockOrder(order);
        var task = tasks.authorizedTask(order);
        if (!planner(task, actor.userId()))
            throw new ServiceException("仅本单唯一专家或牵头专家可维护节点计划", 403);
        tasks.requireServingExpert(task);
        if (!Set.of("WAIT_CONFIRM", "IN_PROGRESS").contains(task.getExecutionStatus()))
            throw new ServiceException("当前执行阶段不能调整计划");
        return task;
    }

    private static List<ServiceTaskRequests.Node> ordered(Submission input, Map<String, Object> plan,
            List<Template> steps) {
        if (input == null || !Objects.equals(plan.get("template_version"), input.templateVersion())
                || input.nodes() == null)
            throw new ServiceException("请刷新节点模板");
        var byCode = new HashMap<String, ServiceTaskRequests.Node>();
        for (var n : input.nodes()) {
            if (n == null || n.getNodeCode() == null
                    || steps.stream().noneMatch(t -> t.code().equals(n.getNodeCode()))
                    || byCode.put(n.getNodeCode(), n) != null)
                throw new ServiceException("计划只能使用当前版本的节点模板，每项限选一次");
        }
        for (var step : steps) {
            if (step.required() && !byCode.containsKey(step.code()))
                throw new ServiceException("请保留必选节点“" + step.name() + "”");
        }
        return steps.stream().filter(t -> byCode.containsKey(t.code())).map(t -> {
            var n = byCode.get(t.code());
            n.setNodeName(t.name());
            return n;
        }).toList();
    }

    static void requireEarlierStepsComplete(List<ServiceTaskNode> nodes, String code) {
        // Hydration orders this list by the template version pinned to this order.
        for (var node : nodes) {
            if (node.getNodeCode().equals(code))
                return;
            if (!Set.of("COMPLETED", "CANCELLED").contains(node.getNodeStatus())) {
                throw new ServiceException("请先完成“" + node.getNodeName() + "”");
            }
        }
    }

    @Transactional
    public void saveDraft(String order, Submission input) {
        var task = lock(order);
        var plan = state(order);
        if (!"PENDING".equals(plan.get("plan_status")))
            throw new ServiceException("仅待定稿的计划可以保存草稿");
        var nodes = ordered(input, plan, steps(plan));
        var allowed = task.getMembers().stream().filter(m -> "ACTIVE".equals(m.getMemberStatus())
                && Set.of("LEAD_EXPERT", "COLLABORATOR").contains(m.getResponsibility()))
                .map(ServiceTaskMember::getUserId).toList();
        for (var node : nodes)
            if ((node.getResponsibleUserId() != null && !allowed.contains(node.getResponsibleUserId()))
                    || !allowed.containsAll(node.getParticipantUserIds()))
                throw new ServiceException("只能选择本单专家");
        store.db.update("update expert_service_node_plan set selected_nodes=? where order_id=?",
                JSON.toJSONString(nodes), order);
    }

    @Transactional
    public void confirm(String order, Submission input) {
        var task = lock(order);
        var plan = state(order);
        var nodes = ordered(input, plan, steps(plan));
        if ("CONFIRMED".equals(plan.get("plan_status"))
                && JSON.toJSONString(nodes).equals(plan.get("selected_nodes")))
            return;
        if (!"PENDING".equals(plan.get("plan_status"))
                || !task.getNodes().isEmpty())
            throw new ServiceException("节点计划已生效，请刷新");
        if (store.exists(
                "select count(*) from expert_service_assignment_confirmation where order_id=? and confirmed_at is null",
                order))
            throw new ServiceException("请等待所有安排专家完成签署确认");
        var users = new HashSet<Long>();
        for (var m : task.getMembers()) {
            if ("ACTIVE".equals(m.getMemberStatus())
                    && Set.of("LEAD_EXPERT", "COLLABORATOR").contains(m.getResponsibility()))
                users.add(m.getUserId());
        }
        java.time.LocalDateTime previous = null;
        for (var n : nodes) {
            ServiceSchedule.node(n, task.getPlannedStart(), task.getPlannedEnd(), true, store.now());
            if (!users.contains(n.getResponsibleUserId()) || tasks.awaitingHandoff(task, n.getResponsibleUserId()))
                throw new ServiceException("请选择当前可履约的专家");
            if (previous != null && previous.isAfter(n.getPlannedEnd()))
                throw new ServiceException("请按节点顺序设置截止时间");
            previous = n.getPlannedEnd();
            addNode(order, task, n);
        }
        store.db.update(
                "update expert_service_node_plan set plan_status='CONFIRMED',selected_nodes=?,confirmed_by=?,confirmed_at=?,division_version=? where order_id=?",
                JSON.toJSONString(nodes), actor.userId(), store.now(), task.getDivisionVersion(), order);
        mapper.insertTimeline(order, "EXECUTION", "PLAN_CONFIRMED", "专家确认节点计划 " + plan.get("template_version"),
                actor.userId(), actor.username());
    }

    private void addNode(String order, ServiceTask task, ServiceTaskRequests.Node node) {
        var members = new LinkedHashSet<Long>(node.getParticipantUserIds());
        members.add(node.getResponsibleUserId());
        if (members.contains(null))
            throw new ServiceException("请选择有效的节点参与专家");
        var now = store.now();
        for (Long user : members) {
            var member = task.getMembers().stream().filter(m -> Objects.equals(m.getUserId(), user)
                    && "ACTIVE".equals(m.getMemberStatus())
                    && Set.of("LEAD_EXPERT", "COLLABORATOR").contains(m.getResponsibility())).findFirst()
                    .orElseThrow(() -> new ServiceException("参与人须是本单在任专家"));
            if (tasks.awaitingHandoff(task, user))
                throw new ServiceException("交接中的专家不能承接新节点");
            store.db.update("""
                    insert into expert_service_node_assignment(order_id,node_code,member_id,duty,started_at)
                    values(?,?,?,?,?)
                    """, order, node.getNodeCode(), member.getMemberId(),
                    user.equals(node.getResponsibleUserId()) ? "OWNER" : "PARTICIPANT", now);
        }
        store.db.update("""
                insert into expert_service_node
                (order_id,node_code,node_name,responsible_user_id,planned_end,progress_percent,node_status,version)
                values(?,?,?,?,?,0,'PENDING',1)
                """, order, node.getNodeCode(), node.getNodeName(), node.getResponsibleUserId(),
                node.getPlannedEnd());
    }

    @Transactional
    public void supplement(String order, ServiceTaskRequests.Node node) {
        var task = lock(order);
        var plan = state(order);
        var steps = steps(plan);
        var template = steps.stream()
                .filter(t -> !t.required() && node != null && t.code().equals(node.getNodeCode()))
                .findFirst().orElseThrow(() -> new ServiceException("请选择可补充的节点"));
        if (!"CONFIRMED".equals(plan.get("plan_status")))
            throw new ServiceException("请先确认当前版本的节点计划");
        if (store.exists("select count(*) from expert_service_node where order_id=? and node_code=?", order,
                template.code()))
            throw new ServiceException("该节点已选用或已有取消记录，请刷新");
        node.setNodeName(template.name());
        ServiceSchedule.node(node, task.getPlannedStart(), task.getPlannedEnd(), true, store.now());
        int position = steps.indexOf(template);
        for (var active : task.getNodes()) {
            int index = 0;
            while (index < steps.size() && !steps.get(index).code().equals(active.getNodeCode()))
                index++;
            if ((index < position && active.getPlannedEnd().isAfter(node.getPlannedEnd()))
                    || (index > position && (active.getPlannedEnd().isBefore(node.getPlannedEnd())
                            || !"PENDING".equals(active.getNodeStatus()))))
                throw new ServiceException("补选节点的时间及进度须符合当前执行顺序");
        }
        addNode(order, task, node);
        mapper.insertTimeline(order, "EXECUTION", "PLAN_SUPPLEMENTED", "补选" + template.name(), actor.userId(),
                actor.username());
    }

    @Transactional
    public void cancel(String order, String code, Cancellation input) {
        lock(order);
        var plan = state(order);
        if (!"CONFIRMED".equals(plan.get("plan_status"))
                || steps(plan).stream().noneMatch(t -> t.code().equals(code) && !t.required()))
            throw new ServiceException("只能取消已选择的可选节点");
        if (input == null || input.reason() == null || input.reason().isBlank() || input.reason().length() > 1000)
            throw new ServiceException("请填写取消原因（最多1000字）");
        var old = store.db.queryForList(
                "select cancel_reason from expert_service_node where order_id=? and node_code=? and cancelled_at is not null",
                String.class, order, code);
        if (!old.isEmpty()) {
            if (old.getFirst().equals(input.reason().trim()))
                return;
            throw new ServiceException("节点已经取消");
        }
        for (String table : List.of("document", "material_ref", "node_handoff", "member_activity",
                "coordination", "issue")) {
            if (store.exists("select count(*) from expert_service_" + table + " where order_id=? and node_code=?",
                    order, code))
                throw new ServiceException("节点已有执行、材料或异常记录，不能取消");
        }
        if (store.exists(
                "select count(*) from expert_service_issue_node n join expert_service_issue i on i.issue_id=n.issue_id where i.order_id=? and n.node_code=?",
                order, code))
            throw new ServiceException("节点已关联异常记录，不能取消");
        if (store.db.update("""
                update expert_service_node
                set node_status='CANCELLED', cancel_reason=?, cancelled_by=?, cancelled_at=?, version=version+1
                where order_id=? and node_code=? and node_status='PENDING' and progress_percent=0
                  and latest_summary is null and activity_time is null
                """, input.reason().trim(), actor.userId(), store.now(), order, code) != 1)
            throw new ServiceException("只能取消尚未开始且没有材料的可选节点");
        store.db.update(
                "update expert_service_node_assignment set ended_at=? where order_id=? and node_code=? and ended_at is null",
                store.now(), order, code);
        mapper.insertTimeline(order, "EXECUTION", "NODE_CANCELLED", "取消节点 " + code + "，原因：" + input.reason().trim(),
                actor.userId(), actor.username());
        if (mapper.countIncompleteNodes(order) == 0)
            mapper.updateExecutionStatus(order, "COMPLETED");
    }
}
