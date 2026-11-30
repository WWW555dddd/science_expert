package com.ruoyi.expert.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceMaterialReference;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.domain.ServiceTaskNode;
import com.ruoyi.expert.domain.ServiceTaskRequests;
import com.ruoyi.expert.mapper.ServiceTaskMapper;
import com.ruoyi.expert.integration.ServiceFilePort;

@Service
public class ServiceTaskService {
    private static final Set<String> RESPONSIBILITIES = Set.of("BUSINESS", "LEAD_EXPERT",
            "COLLABORATOR", "CUSTOMER", "REPORT_REVIEWER", "FINANCE_REVIEWER",
            "CREDIT_MANAGER");
    private static final Set<String> EXPERT_RESPONSIBILITIES = Set.of("LEAD_EXPERT",
            "COLLABORATOR");

    @org.springframework.beans.factory.annotation.Autowired
    private ExternalConsentVerifier upstreamConsent;
    private final ServiceTaskMapper taskMapper;
    @org.springframework.beans.factory.annotation.Autowired
    WorkflowStore workflow;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    SettlementEligibility finance;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    EvaluationEligibility feedback;

    ServiceTask internalTask(String order) {
        return hydrate(taskMapper.selectById(order));
    }

    private final ServiceOperator operator;
    private final ServiceFilePort files;

    public ServiceTaskService(ServiceTaskMapper taskMapper, ServiceOperator operator, ServiceFilePort files) {
        this.taskMapper = taskMapper;
        this.operator = operator;
        this.files = files;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ServiceTask receiveConfirmedAssignment(
            ServiceTaskRequests.ConfirmedAssignment assignment) {
        validateAssignment(assignment, false);
        return getOverview(storeAssignment(assignment, false));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String receiveAssignmentEvent(ServiceTaskRequests.ConfirmedAssignment assignment) {
        if (!operator.permissions().contains("expert:service:assignment:sync"))
            throw new ServiceException("仅授权接口账号可同步生效安排", 403);
        validateAssignment(assignment, true);
        return storeAssignment(assignment, true);
    }

    private String storeAssignment(ServiceTaskRequests.ConfirmedAssignment assignment, boolean external) {
        String fingerprint = fingerprint(assignment);
        LocalDateTime now = workflow == null ? LocalDateTime.now() : workflow.now();
        ServiceTask task = new ServiceTask();
        task.setOrderId(UUID.randomUUID().toString());
        task.setWorkOrderNo("SERVICE-" + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 16).toUpperCase());
        task.setSourceEventId(assignment.getEventId());
        task.setEventFingerprint(fingerprint);
        task.setTaskId(assignment.getTaskId());
        task.setDispatchId(assignment.getDispatchId());
        task.setScheduleId(assignment.getScheduleId());
        task.setDivisionVersion(assignment.getDivisionVersion());
        task.setOrganizationId(assignment.getOrganizationId());
        task.setServiceType(assignment.getServiceType());
        task.setServiceScope(assignment.getServiceScope());
        task.setServiceLocation(assignment.getServiceLocation());
        task.setPlannedStart(assignment.getPlannedStart());
        task.setPlannedEnd(assignment.getPlannedEnd());
        task.setApprovedBudget(assignment.getApprovedBudget());
        task.setExecutionStatus("WAIT_CONFIRM");
        task.setReportStatus("NOT_SUBMITTED");
        task.setExpenseStatus("NOT_APPLIED");
        task.setEvaluationStatus("NOT_STARTED");
        task.setVersion(1);
        task.setCreateBy(operator.username());
        task.setCreateTime(now);
        task.setUpdateTime(now);
        taskMapper.insertOrder(task);
        ServiceTask received = taskMapper.selectBySourceEventId(assignment.getEventId());
        if (received == null || !fingerprint.equals(received.getEventFingerprint())) {
            throw new ServiceException("同一生效安排或事件已有不同工单内容");
        }
        if (!task.getOrderId().equals(received.getOrderId())) {
            return received.getOrderId();
        }

        for (ServiceTaskRequests.Member input : assignment.getMembers()) {
            ServiceTaskMember member = new ServiceTaskMember();
            member.setOrderId(task.getOrderId());
            member.setUserId(input.getUserId());
            member.setExpertId(input.getExpertId());
            member.setResponsibility(input.getResponsibility());
            boolean externalExpert = external && EXPERT_RESPONSIBILITIES.contains(input.getResponsibility());
            boolean verified = externalExpert && upstreamConsent.verified(assignment,input,now);
            member.setMemberStatus(externalExpert && !verified ? "AWAIT_SIGNATURE" : "ACTIVE");
            if (externalExpert) {
                workflow.db.update("""
                        insert into expert_service_assignment_confirmation
                        (invitation_id,order_id,user_id,demand_version,demand_content,confirmed_at,authority_receipt)
                        values(?,?,?,?,?,?,?)
                        """, UUID.randomUUID().toString(),task.getOrderId(),input.getUserId(),
                        Objects.requireNonNullElse(assignment.getDemandVersion(),assignment.getDivisionVersion()),
                        Objects.requireNonNullElse(assignment.getDemandContent(),assignment.getServiceScope()),
                        verified ? now : null, verified ? JSON.toJSONString(input.getConsentReceipt()) : null);
            }
            member.setDivisionVersion(assignment.getDivisionVersion());
            member.setJoinedTime(now);
            taskMapper.insertMember(member);
        }
        workflow.db.update("insert into expert_service_node_plan(order_id,template_version,plan_status) values(?,?,'PENDING')",
                task.getOrderId(),ServiceNodePlan.VERSION);
        taskMapper.insertTimeline(task.getOrderId(), "INTAKE", "ASSIGNMENT_RECEIVED",
                "已接收生效安排并建立服务工单", operator.userId(), operator.username());
        return task.getOrderId();
    }

    @Transactional(readOnly = true)
    public ServiceTask authorizedTask(String orderId) {
        ServiceTask task = taskMapper.selectById(orderId);
        if (task == null) {
            throw new ServiceException("服务工单不存在");
        }
        if (!Objects.equals(task.getOrganizationId(), operator.organizationId())) {
            throw forbidden();
        }
        ServiceTask hydrated = hydrate(task);
        boolean member = hydrated.getMembers().stream()
                .anyMatch(item -> Objects.equals(item.getUserId(), operator.userId())
                        && "ACTIVE".equals(item.getMemberStatus()));
        if (!member) {
            throw forbidden();
        }
        return hydrated;
    }

    public ServiceTask settlementTask(String order) {
        var task = taskMapper.selectById(order);
        if (task == null || !Objects.equals(task.getOrganizationId(), operator.organizationId()))
            throw forbidden();
        if (workflow != null && workflow.batchAccess(order, operator.userId())) {
            task = hydrate(task);
            task.setSettlementOnly(task.getMembers().stream().noneMatch(
                    m -> operator.userId().equals(m.getUserId()) && "ACTIVE".equals(m.getMemberStatus())));
            return task;
        }
        return authorizedTask(order);
    }

    public Map<String, Object> reportInput(String orderId) {
        var task = getOverview(orderId);
        if (!canReadProcessMaterials(task)) {
            throw new ServiceException("当前任务职责无权读取报告编制材料", 403);
        }
        return Map.of("taskId", task.getTaskId(), "divisionVersion", task.getDivisionVersion(),
                "scope", task.getServiceScope(), "nodes", task.getNodes(), "materials", task.getMaterials());
    }

    public boolean hasDuty(ServiceTask task, String... duties) {
        return task.getMembers().stream().anyMatch(m -> Objects.equals(m.getUserId(), operator.userId())
                && "ACTIVE".equals(m.getMemberStatus()) && Set.of(duties).contains(m.getResponsibility()));
    }

    public boolean reportReady(ServiceTask task) {
        return task.isReportReady();
    }

    boolean customerResultOnly(ServiceTask task) {
        return hasDuty(task, "CUSTOMER") && task.getMembers().stream()
                .noneMatch(m -> Objects.equals(operator.userId(), m.getUserId())
                        && "ACTIVE".equals(m.getMemberStatus())
                        && !"CUSTOMER".equals(m.getResponsibility()));
    }

    boolean resultClosed(ServiceTask task) {
        return Set.of("ARCHIVED", "TERMINATED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus());
    }

    private ServiceTask customerResult(ServiceTask task) {
        var result = new ServiceTask.CustomerResult();
        result.setCustomerResultOnly(true);
        result.setOrderId(task.getOrderId());
        result.setWorkOrderNo(task.getWorkOrderNo());
        result.setServiceType(task.getServiceType());
        result.setServiceScope(task.getServiceScope());
        result.setReportReady(reportReady(task));
        result.setOutcomeClosed(resultClosed(task));
        result.setVisibleSections(result.isReportReady() ? List.of("report", "feedback") : List.of());
        return result;
    }

    public List<String> sections(ServiceTask task) {
        if (customerResultOnly(task))
            return reportReady(task) ? List.of("report", "feedback") : List.of();
        var result = new java.util.ArrayList<String>();
        result.add("overview");
        if (task.isSettlementOnly()) {
            result.add("finance");
            result.add("feedback");
            return result;
        }
        boolean business = hasDuty(task, "BUSINESS");
        boolean expert = hasDuty(task, "LEAD_EXPERT", "COLLABORATOR");
        if (business || expert)
            result.add("execution");
        if (business || expert)
            result.add("coordination");
        if (business || expert || hasDuty(task, "REPORT_REVIEWER")
                || reportReady(task) && hasDuty(task, "CUSTOMER"))
            result.add("report");
        boolean exceptionalFinance = workflow != null
                && (workflow.terminated(task.getOrderId()) || task.getMembers().stream()
                        .anyMatch(m -> m.getExpertId() != null && !"ACTIVE".equals(m.getMemberStatus())
                                && (m.getUserId().equals(operator.userId()) || hasDuty(task, "FINANCE_REVIEWER"))));
        if ((exceptionalFinance && (expert || hasDuty(task, "FINANCE_REVIEWER")
                || workflow.batchAccess(task.getOrderId(), operator.userId()))) || business
                || hasDuty(task, "FINANCE_REVIEWER")
                || ((expert || hasDuty(task, "FINANCE_REVIEWER")) && reportReady(task)
                        && (Set.of("COMPLETED", "ARCHIVED").contains(task.getExecutionStatus())
                                || finance != null && finance.availableClaimBatches(task).stream()
                                        .anyMatch(b -> operator.userId().equals(b.beneficiary())))))
            result.add("finance");
        if (business || (reportReady(task) && (expert || hasDuty(task, "CUSTOMER", "REPORT_REVIEWER")))
                || (hasDuty(task, "CREDIT_MANAGER") && taskMapper.countRatings(task.getOrderId()) > 0))
            result.add("feedback");
        result.add("history");
        return result;
    }

    public ServiceTask requireSection(String orderId, String section) {
        var task = Set.of("finance", "feedback").contains(section) ? settlementTask(orderId)
                : authorizedTask(orderId);
        if (!sections(task).contains(section))
            throw new ServiceException("尚未到达本人办理阶段或无此项职责", 403);
        return task;
    }

    @Transactional(readOnly = true)
    public ServiceTask getDetail(String orderId) {
        var task = getOverview(orderId);
        if (task.isCustomerResultOnly() || task.getMembers().isEmpty())
            return task;
        var ids = task.getMembers().stream().map(ServiceTaskMember::getUserId).distinct().toList();
        var names = new java.util.HashMap<Long, String>();
        for (var account : taskMapper.selectMemberNames(ids)) {
            names.put(account.getUserId(), account.getDisplayName());
        }
        task.getMembers().forEach(member -> member.setDisplayName(names.get(member.getUserId())));
        return task;
    }

    @Transactional(readOnly = true)
    public ServiceTask getOverview(String orderId) {
        // MyBatis may return this same object again within the workflow transaction.
        var task = new ServiceTask();
        org.springframework.beans.BeanUtils.copyProperties(settlementTask(orderId), task);
        if (customerResultOnly(task))
            return customerResult(task);
        if (hasDuty(task, "LEAD_EXPERT", "COLLABORATOR"))
            task.setAwaitingHandoff(awaitingHandoff(task, operator.userId()));
        task.setVisibleSections(sections(task));
        if (hasDuty(task, "BUSINESS")) {
            if (workflow != null)
                task.setPreparationId(workflow.db.queryForList(
                        "select preparation_id from expert_service_preparation where order_id=?", String.class,
                        orderId)
                        .stream().findFirst().orElse(null));
            return task;
        }
        var sections = task.getVisibleSections();
        if (!sections.contains("finance"))
            task.setExpenseStatus(null);
        if (!sections.contains("feedback"))
            task.setEvaluationStatus(null);
        if (!sections.contains("report")) {
            task.setReportReady(
                    (sections.contains("finance") || sections.contains("feedback")) && reportReady(task));
            task.setReportStatus(null);
        }
        if (task.isSettlementOnly()) {
            redactSettlement(task);
            task.setMembers(task.getMembers().stream()
                    .filter(m -> operator.userId().equals(m.getUserId()) && m.getExpertId() != null).toList());
            task.setNodes(List.of());
            task.setTimeline(List.of());
            task.setMaterials(List.of());
            return task;
        }
        boolean expert = hasDuty(task, "LEAD_EXPERT", "COLLABORATOR");
        boolean lead = hasDuty(task, "LEAD_EXPERT");
        boolean reviewer = hasDuty(task, "REPORT_REVIEWER");
        boolean showExperts = expert || reviewer || (reportReady(task) && hasDuty(task, "CREDIT_MANAGER"));
        task.setTimeline(List.of());
        task.setMaterials(task.getMaterials().stream().filter(m -> reviewer
                || (expert && (Objects.equals(m.getSubmittedBy(), operator.userId())
                        || task.getNodes().stream().anyMatch(n -> n.getNodeCode().equals(m.getNodeCode())
                                && Objects.equals(n.getResponsibleUserId(), operator.userId())))))
                .toList());
        task.setNodes(task.getNodes().stream().filter(n -> expert || reviewer).filter(n -> lead || reviewer
                || Objects.equals(n.getResponsibleUserId(), operator.userId())).map(n -> {
                    if (lead && !Objects.equals(n.getResponsibleUserId(), operator.userId())) {
                        var visibleNode = new ServiceTaskNode();
                        org.springframework.beans.BeanUtils.copyProperties(n, visibleNode);
                        visibleNode.setLatestSummary(null);
                        return visibleNode;
                    }
                    return n;
                }).toList());
        task.setMembers(task.getMembers().stream().filter(m -> Objects.equals(m.getUserId(), operator.userId())
                || (showExperts && ("ACTIVE".equals(m.getMemberStatus()) || reviewer && reportReady(task))
                        && EXPERT_RESPONSIBILITIES.contains(m.getResponsibility())))
                .toList());
        task.setApprovedBudget(null);
        task.setSourceEventId(null);
        task.setEventFingerprint(null);
        task.setCreateBy(null);
        task.setDispatchId(null);
        if (task.isSettlementOnly()) {
            task.setServiceScope(null);
            task.setServiceLocation(null);
            task.setScheduleId(null);
            task.setTaskId(null);
            task.setDivisionVersion(null);
        }
        return task;
    }

    private void redactSettlement(ServiceTask task) {
        task.setApprovedBudget(null);
        task.setSourceEventId(null);
        task.setEventFingerprint(null);
        task.setScheduleId(null);
        task.setTaskId(null);
        task.setDivisionVersion(null);
        task.setServiceLocation(null);
        task.setServiceScope(null);
        task.setDispatchId(null);
        task.setCreateBy(null);
        task.setPlannedStart(null);
        task.setPlannedEnd(null);
    }

    boolean awaitingHandoff(ServiceTask task, Long user) {
        return workflow != null && workflow.replacingExperts(task.getOrderId()).contains(user);
    }

    void requireServingExpert(ServiceTask task) {
        if (awaitingHandoff(task, operator.userId()))
            throw new ServiceException("经办已决定更换专家，本人履约办理已停止，请等待交接", 403);
    }

    private boolean canReadProcessMaterials(ServiceTask task) {
        return hasDuty(task, "BUSINESS", "LEAD_EXPERT", "COLLABORATOR")
                || (hasDuty(task, "REPORT_REVIEWER") && !"NOT_SUBMITTED".equals(task.getReportStatus()));
    }

    @Transactional
    public ServiceTask confirmExecution(String orderId) {
        taskMapper.lockOrder(orderId);
        ServiceTask task = authorizedTask(orderId);
        requireExpert(task);
        requireServingExpert(task);
        if (!Set.of("WAIT_CONFIRM", "IN_PROGRESS").contains(task.getExecutionStatus())) {
            throw new ServiceException("当前执行阶段不能启动节点");
        }
        if (task.getNodes().isEmpty() || workflow.exists("select count(*) from expert_service_node_plan where order_id=? and plan_status='PENDING'", orderId))
            throw new ServiceException("请先由唯一专家或牵头专家确认执行节点计划");
        if (taskMapper.confirmMember(orderId, operator.userId()) > 0) {
            taskMapper.updateExecutionStatus(orderId, "IN_PROGRESS");
            taskMapper.insertTimeline(orderId, "EXECUTION", "EXPERT_CONFIRMED",
                    "专家已确认任务并启动服务", operator.userId(), operator.username());
        }
        return getOverview(orderId);
    }

    @Transactional
    public ServiceTask recordProgress(String orderId,
            ServiceTaskRequests.ProgressUpdate update) {
        taskMapper.lockOrder(orderId);
        ServiceTask task = authorizedTask(orderId);
        requireExpert(task);
        requireServingExpert(task);
        if (taskMapper.confirmed(orderId, operator.userId()) == 0) {
            throw new ServiceException("请先确认本人任务");
        }
        if (!"IN_PROGRESS".equals(task.getExecutionStatus())) {
            throw new ServiceException("当前工单尚未启动或已经完成，不能登记节点进度");
        }
        if (update == null || StringUtils.isEmpty(update.getNodeCode())
                || update.getProgressPercent() == null || update.getProgressPercent() < 0
                || update.getProgressPercent() > 100
                || update.getExecutionSummary() == null || update.getExecutionSummary().isBlank()
                || update.getExecutionSummary().length() > 1000) {
            throw new ServiceException("节点进度、完成比例和执行说明不能为空");
        }
        ServiceTaskNode node = taskMapper.selectNode(orderId, update.getNodeCode());
        if (node == null) {
            throw new ServiceException("执行节点不存在");
        }
        if (!Objects.equals(node.getResponsibleUserId(), operator.userId())) {
            throw new ServiceException("只能更新本人负责的执行节点", 403);
        }
        if (workflow != null) {
            if (workflow.exists("select count(*) from expert_service_node_plan where order_id=? and plan_status='CONFIRMED'",
                    orderId)) {
                ServiceNodePlan.requireEarlierStepsComplete(task.getNodes(), node.getNodeCode());
            }
            workflow.guardNode(orderId, node.getNodeCode(), false);
            workflow.activity(orderId, node.getNodeCode());
        }
        validateMaterial(update);
        if (node.getProgressPercent() > update.getProgressPercent() || "COMPLETED".equals(node.getNodeStatus())) {
            throw new ServiceException("已登记的节点进度不能回退，已完成节点不能改写");
        }
        if (StringUtils.isNotEmpty(update.getFileId())) {
            files.verify(update.getFileId(), update.getFileVersion(), update.getContentHash(), orderId,
                    operator.userId());
            if (workflow != null && !workflow.exists("""
                    select count(*) from expert_service_document where order_id=? and file_id=? and file_version=?
                      and purpose='PROCESS' and node_code=? and uploaded_by=?
                    """, orderId, update.getFileId(), update.getFileVersion(), node.getNodeCode(),
                    operator.userId()))
                throw new ServiceException("只能引用本人在当前节点提交的过程材料", 403);
        }
        int changed = taskMapper.updateNodeProgress(orderId, update.getNodeCode(),
                update.getProgressPercent(), update.getProgressPercent() == 100 ? "COMPLETED"
                        : "IN_PROGRESS",
                update.getExecutionSummary(), node.getVersion());
        if (changed != 1) {
            throw new ServiceException("节点已经被其他操作更新，请刷新后重试");
        }
        if (StringUtils.isNotEmpty(update.getFileId()) && task.getMaterials().stream()
                .noneMatch(ref -> node.getNodeCode().equals(ref.getNodeCode())
                        && update.getFileId().equals(ref.getFileId())
                        && update.getFileVersion().equals(ref.getFileVersion()))) {
            ServiceMaterialReference material = new ServiceMaterialReference();
            material.setOrderId(orderId);
            material.setNodeCode(update.getNodeCode());
            material.setFileId(update.getFileId());
            material.setFileVersion(update.getFileVersion());
            material.setContentHash(update.getContentHash().toLowerCase());
            material.setSubmittedBy(operator.userId());
            material.setSubmittedTime(workflow == null ? LocalDateTime.now() : workflow.now());
            taskMapper.insertMaterial(material);
        }
        String executionStatus = taskMapper.countIncompleteNodes(orderId) == 0 ? "COMPLETED"
                : "IN_PROGRESS";
        taskMapper.updateExecutionStatus(orderId, executionStatus);
        taskMapper.insertTimeline(orderId, "EXECUTION", "NODE_PROGRESS_UPDATED",
                "【节点：" + node.getNodeName() + "】" + node.getProgressPercent() + "% → " + update.getProgressPercent()
                        + "%；" + update.getExecutionSummary(),
                operator.userId(), operator.username());
        return getOverview(orderId);
    }

    public List<ServiceTask> listVisible(Long userId, Long organizationId, com.ruoyi.expert.domain.ServiceSearch filter) {
        var rows = taskMapper.selectVisible(userId, organizationId, filter);
        // Preserve PageHelper's total while redacting list rows.
        rows.replaceAll(task -> {
            if (task.isCustomerResultOnly())
                return customerResult(task);
            task.setApprovedBudget(null);
            task.setEventFingerprint(null);
            task.setSourceEventId(null);
            task.setDispatchId(null);
            task.setCreateBy(null);
            task.setReportStatus(null);
            task.setExpenseStatus(null);
            task.setEvaluationStatus(null);
            if (task.isSettlementOnly())
                redactSettlement(task);
            task.setNextActor(Set.of("ARCHIVED", "TERMINATED_ARCHIVED").contains(task.getExecutionStatus()) ? "已归档"
                    : task.getTodoCount() > 0 ? "有 " + task.getTodoCount() + " 项待你办理" : "等待其他人员或外部结果");
            return task;
        });
        return rows;
    }

    @Transactional
    public ServiceTask archive(String orderId) {
        taskMapper.lockOrder(orderId);
        var task = getOverview(orderId);
        requireBusinessOperator(task);
        if ("ARCHIVED".equals(task.getExecutionStatus())) {
            return task;
        }
        if (workflow != null && workflow.terminated(orderId)) {
            if ("TERMINATED_ARCHIVED".equals(task.getExecutionStatus()))
                return task;
            if (!readyToArchive(task))
                throw new ServiceException("请先完成全部任职批次结算、预算和交接");
            taskMapper.updateExecutionStatus(orderId, "TERMINATED_ARCHIVED");
            taskMapper.insertTimeline(orderId, "ARCHIVE", "TERMINATED_ARCHIVED", "终止工单结算后归档", operator.userId(),
                    operator.username());
            return getOverview(orderId);
        }
        if (!readyToArchive(task)) {
            throw new ServiceException("请先完成执行节点、报告审核、费用对账、评价审核及未结异常");
        }
        taskMapper.updateExecutionStatus(orderId, "ARCHIVED");
        taskMapper.insertTimeline(orderId, "ARCHIVE", "ORDER_ARCHIVED", "业务经办人员确认工单阶段完成并归档",
                operator.userId(), operator.username());
        return getOverview(orderId);
    }

    /** Shared by the authorized workflow projection and the transactional archive command. */
    public boolean readyToArchive(ServiceTask task) {
        return archiveBlockers(task).isEmpty();
    }

    List<String> archiveBlockers(ServiceTask task) {
        String order = task.getOrderId();
        var blockers = new ArrayList<String>();
        if (taskMapper.countPendingBudgets(order) > 0) blockers.add("预算调整待审批");
        if (taskMapper.countOpenCases(order) > 0) blockers.add("交接或协调未结束");
        if ((finance != null && !finance.settlementsClosed(task)) || (workflow != null && workflow.unsettled(order)))
            blockers.add("任职批次结算未完成");
        if (workflow != null) {
            if (workflow.exists("select count(*) from expert_service_evaluation where order_id=? and rating_status in ('PENDING','APPEALED')", order))
                blockers.add("评价审核或申诉待处理");
            if (workflow.exists("select count(*) from expert_service_change_request where order_id=? and state in ('PENDING','REQUESTED')", order))
                blockers.add("执行安排变更待确认");
            if (workflow.terminated(order)) {
                if (!"TERMINATED".equals(task.getExecutionStatus())) blockers.add("等待终止生效");
                return blockers;
            }
            if (workflow.exists("select count(*) from expert_service_issue where order_id=? and issue_status in ('PENDING','PAUSED','REPLACING','RESUME_PENDING','CONTACTED','AWAITING_ADJUSTMENT')", order))
                blockers.add("执行异常尚未关闭");
        }
        if (!"COMPLETED".equals(task.getExecutionStatus())) blockers.add("服务执行未完成");
        if (!reportReady(task)) blockers.add("正式报告待通过");
        if (!"RECONCILED".equals(task.getExpenseStatus())) blockers.add("费用待对账");
        if (!(feedback == null ? "REVIEWED".equals(task.getEvaluationStatus()) : feedback.requiredEvaluationsComplete(task)))
            blockers.add("适用评价待完成");
        if (!"CONFIRMED".equals(taskMapper.latestResultDecision(order))) blockers.add("服务结果待确认");
        return blockers;
    }

    private void requireBusinessOperator(ServiceTask task) {
        if (task.getMembers().stream().noneMatch(member -> Objects.equals(member.getUserId(), operator.userId())
                && "ACTIVE".equals(member.getMemberStatus()) && "BUSINESS".equals(member.getResponsibility()))) {
            throw new ServiceException("仅本任务业务经办人员可办理", 403);
        }
    }

    private ServiceTask hydrate(ServiceTask task) {
        task.setMembers(taskMapper.selectMembers(task.getOrderId()));
        task.setNodes(taskMapper.selectNodes(task.getOrderId()));
        if (workflow != null) {
            var paused = workflow.pausedNodes(task.getOrderId());
            var pending = workflow.db.queryForList(
                    "select original_user_id from expert_service_coordination where order_id=? and case_status='CONFIRMING'",
                    Long.class, task.getOrderId());
            var participants = new java.util.HashMap<String, java.util.List<Long>>();
            workflow.db.query("""
                    select a.node_code,m.user_id from expert_service_node_assignment a
                    join expert_service_member m on m.member_id=a.member_id
                    where a.order_id=? and a.ended_at is null and m.member_status='ACTIVE'
                    """, (org.springframework.jdbc.core.RowCallbackHandler) row ->
                    participants.computeIfAbsent(row.getString(1), k -> new java.util.ArrayList<>()).add(row.getLong(2)),
                    task.getOrderId());
            task.getNodes().forEach(n -> {
                n.setParticipantUserIds(participants.getOrDefault(n.getNodeCode(), List.of()));
                n.setPaused(paused.contains(n.getNodeCode()));
                n.setConfirmationPending(
                        !"COMPLETED".equals(n.getNodeStatus()) && pending.contains(n.getResponsibleUserId()));
            });
        }
        task.setMaterials(taskMapper.selectMaterials(task.getOrderId()));
        task.setTimeline(taskMapper.selectTimeline(task.getOrderId()));
        return task;
    }

    private void validateAssignment(ServiceTaskRequests.ConfirmedAssignment assignment, boolean integration) {
        if (assignment != null && ((assignment.getDemandVersion() != null && (assignment.getDemandVersion().isBlank()
                || assignment.getDemandVersion().length() > 80)) || (assignment.getDemandContent() != null
                && (assignment.getDemandContent().isBlank() || assignment.getDemandContent().length() > 16000))))
            throw new ServiceException("请核对需求版本和需求全文");
        if (assignment == null || StringUtils.isEmpty(assignment.getEventId())
                || StringUtils.isEmpty(assignment.getTaskId())
                || StringUtils.isEmpty(assignment.getDispatchId())
                || StringUtils.isEmpty(assignment.getScheduleId())
                || StringUtils.isEmpty(assignment.getDivisionVersion())
                || StringUtils.isEmpty(assignment.getServiceType())
                || StringUtils.isEmpty(assignment.getServiceScope())
                || assignment.getOrganizationId() == null
                || assignment.getPlannedStart() == null
                || assignment.getPlannedEnd() == null
                || assignment.getApprovedBudget() == null
                || assignment.getApprovedBudget().signum() < 0
                || assignment.getMembers() == null || assignment.getMembers().isEmpty()) {
            throw new ServiceException("已确认安排缺少建立工单所需信息");
        }
        if (!Objects.equals(assignment.getOrganizationId(), operator.organizationId())) {
            throw forbidden();
        }
        ServiceSchedule.period(assignment.getPlannedStart(), assignment.getPlannedEnd(), true);
        boolean assignedBusinessOperator = false;
        for (ServiceTaskRequests.Member member : assignment.getMembers()) {
            if (member == null || member.getUserId() == null || member.getResponsibility() == null
                    || !RESPONSIBILITIES.contains(member.getResponsibility())) {
                throw new ServiceException("安排中包含无效的任务成员职责");
            }
            if (EXPERT_RESPONSIBILITIES.contains(member.getResponsibility())
                    && StringUtils.isEmpty(member.getExpertId())) {
                throw new ServiceException("专家成员缺少权威专家标识");
            }
            if ((integration || Objects.equals(member.getUserId(), operator.userId()))
                    && "BUSINESS".equals(member.getResponsibility())) {
                assignedBusinessOperator = true;
            }
        }
        if (!assignedBusinessOperator) {
            throw new ServiceException(integration ? "生效安排缺少业务经办人员" : "当前业务经办人员不在该任务的生效安排中", 403);
        }
        Set<Long> expertUsers = assignment.getMembers().stream()
                .filter(member -> EXPERT_RESPONSIBILITIES.contains(member.getResponsibility()))
                .map(ServiceTaskRequests.Member::getUserId).collect(java.util.stream.Collectors.toSet());
        long expertCount = assignment.getMembers().stream()
                .filter(m -> EXPERT_RESPONSIBILITIES.contains(m.getResponsibility())).count();
        long leads = assignment.getMembers().stream().filter(m -> "LEAD_EXPERT".equals(m.getResponsibility()))
                .count();
        if (expertUsers.isEmpty() || expertUsers.size() != expertCount || (expertCount > 1 && leads != 1)) {
            throw new ServiceException("专家成员不能重复，多专家工单须有一位牵头专家");
        }
    }

    private void requireExpert(ServiceTask task) {
        boolean expert = task.getMembers().stream()
                .anyMatch(member -> Objects.equals(member.getUserId(), operator.userId())
                        && "ACTIVE".equals(member.getMemberStatus())
                        && EXPERT_RESPONSIBILITIES.contains(member.getResponsibility()));
        if (!expert) {
            throw new ServiceException("只有本任务专家可以办理执行节点", 403);
        }
    }

    private static void validateMaterial(ServiceTaskRequests.ProgressUpdate update) {
        boolean any = StringUtils.isNotEmpty(update.getFileId())
                || StringUtils.isNotEmpty(update.getFileVersion())
                || StringUtils.isNotEmpty(update.getContentHash());
        if (!any) {
            return;
        }
        if (StringUtils.isEmpty(update.getFileId()) || StringUtils.isEmpty(update.getFileVersion())
                || update.getContentHash() == null
                || !update.getContentHash().matches("[0-9a-fA-F]{64}")) {
            throw new ServiceException("材料必须提供有效的文件标识、版本和内容摘要");
        }
    }

    static String fingerprint(Object value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(JSON.toJSONString(value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new IllegalStateException("无法计算安排事件摘要", exception);
        }
    }

    private static ServiceException forbidden() {
        return new ServiceException("无权查看该服务任务", 403);
    }
}
