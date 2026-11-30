package com.ruoyi.expert.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 接收生效安排后建立的服务工单。
 */
public class ServiceTask {
    @com.fasterxml.jackson.annotation.JsonIncludeProperties({ "orderId", "workOrderNo", "serviceType",
            "serviceScope",
            "customerResultOnly", "reportReady", "outcomeClosed", "visibleSections" })
    public static final class CustomerResult extends ServiceTask {
    }

    private boolean awaitingHandoff;

    public boolean isAwaitingHandoff() {
        return awaitingHandoff;
    }

    public void setAwaitingHandoff(boolean value) {
        awaitingHandoff = value;
    }

    private boolean customerResultOnly;
    private boolean reportReady;
    private boolean outcomeClosed;
    private String preparationId;

    public boolean isCustomerResultOnly() {
        return customerResultOnly;
    }

    public void setCustomerResultOnly(boolean value) {
        customerResultOnly = value;
    }

    public boolean isReportReady() {
        return reportReady || "APPROVED".equals(reportStatus) || "ARCHIVED".equals(reportStatus);
    }

    public void setReportReady(boolean value) {
        reportReady = value;
    }

    public boolean isOutcomeClosed() {
        return outcomeClosed;
    }

    public void setOutcomeClosed(boolean value) {
        outcomeClosed = value;
    }

    public String getPreparationId() {
        return preparationId;
    }

    public void setPreparationId(String value) {
        preparationId = value;
    }

    private List<String> visibleSections = List.of();

    public List<String> getVisibleSections() {
        return visibleSections;
    }

    public void setVisibleSections(List<String> value) {
        visibleSections = value;
    }

    private String orderId;

    private String workOrderNo;
    private String sourceEventId;
    private String eventFingerprint;
    private String taskId;
    private String dispatchId;
    private String scheduleId;
    private String divisionVersion;
    private Long organizationId;
    private String serviceType;
    private String serviceScope;
    private String serviceLocation;
    private LocalDateTime plannedStart;
    private LocalDateTime plannedEnd;
    private BigDecimal approvedBudget;
    private String executionStatus;
    private String reportStatus;
    private String expenseStatus;
    private String evaluationStatus;
    private Integer version;
    private String createBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private List<ServiceTaskMember> members = List.of();
    private List<ServiceTaskNode> nodes = List.of();
    private List<ServiceMaterialReference> materials = List.of();
    private List<Map<String, Object>> timeline = List.of();

    public String getOrderId() {
        return orderId;
    }

    public void setOrderId(String orderId) {
        this.orderId = orderId;
    }

    public String getWorkOrderNo() {
        return workOrderNo;
    }

    public void setWorkOrderNo(String workOrderNo) {
        this.workOrderNo = workOrderNo;
    }

    public String getSourceEventId() {
        return sourceEventId;
    }

    public void setSourceEventId(String sourceEventId) {
        this.sourceEventId = sourceEventId;
    }

    public String getEventFingerprint() {
        return eventFingerprint;
    }

    public void setEventFingerprint(String eventFingerprint) {
        this.eventFingerprint = eventFingerprint;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getDispatchId() {
        return dispatchId;
    }

    public void setDispatchId(String dispatchId) {
        this.dispatchId = dispatchId;
    }

    public String getScheduleId() {
        return scheduleId;
    }

    public void setScheduleId(String scheduleId) {
        this.scheduleId = scheduleId;
    }

    public String getDivisionVersion() {
        return divisionVersion;
    }

    public void setDivisionVersion(String divisionVersion) {
        this.divisionVersion = divisionVersion;
    }

    public Long getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(Long organizationId) {
        this.organizationId = organizationId;
    }

    public String getServiceType() {
        return serviceType;
    }

    public void setServiceType(String serviceType) {
        this.serviceType = serviceType;
    }

    public String getServiceScope() {
        return serviceScope;
    }

    public void setServiceScope(String serviceScope) {
        this.serviceScope = serviceScope;
    }

    public String getServiceLocation() {
        return serviceLocation;
    }

    public void setServiceLocation(String serviceLocation) {
        this.serviceLocation = serviceLocation;
    }

    public LocalDateTime getPlannedStart() {
        return plannedStart;
    }

    public void setPlannedStart(LocalDateTime plannedStart) {
        this.plannedStart = plannedStart;
    }

    public LocalDateTime getPlannedEnd() {
        return plannedEnd;
    }

    public void setPlannedEnd(LocalDateTime plannedEnd) {
        this.plannedEnd = plannedEnd;
    }

    public BigDecimal getApprovedBudget() {
        return approvedBudget;
    }

    public void setApprovedBudget(BigDecimal approvedBudget) {
        this.approvedBudget = approvedBudget;
    }

    public String getExecutionStatus() {
        return executionStatus;
    }

    public void setExecutionStatus(String executionStatus) {
        this.executionStatus = executionStatus;
    }

    public String getReportStatus() {
        return reportStatus;
    }

    public void setReportStatus(String reportStatus) {
        this.reportStatus = reportStatus;
    }

    public String getExpenseStatus() {
        return expenseStatus;
    }

    public void setExpenseStatus(String expenseStatus) {
        this.expenseStatus = expenseStatus;
    }

    public String getEvaluationStatus() {
        return evaluationStatus;
    }

    public void setEvaluationStatus(String evaluationStatus) {
        this.evaluationStatus = evaluationStatus;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getCreateBy() {
        return createBy;
    }

    public void setCreateBy(String createBy) {
        this.createBy = createBy;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }

    public List<ServiceTaskMember> getMembers() {
        return members;
    }

    public void setMembers(List<ServiceTaskMember> members) {
        this.members = members;
    }

    public List<Map<String, Object>> getTimeline() {
        return timeline;
    }

    public void setTimeline(List<Map<String, Object>> timeline) {
        this.timeline = timeline;
    }

    private boolean settlementOnly;
    private int openIssueCount, todoCount;
    private String nextActor;

    public boolean isSettlementOnly() {
        return settlementOnly;
    }

    public void setSettlementOnly(boolean value) {
        settlementOnly = value;
    }

    public int getOpenIssueCount() {
        return openIssueCount;
    }

    public void setOpenIssueCount(int value) {
        openIssueCount = value;
    }

    public int getTodoCount() {
        return todoCount;
    }

    public void setTodoCount(int value) {
        todoCount = value;
    }

    public String getNextActor() {
        return nextActor;
    }

    public void setNextActor(String value) {
        nextActor = value;
    }

    public List<ServiceTaskNode> getNodes() {
        return nodes;
    }

    public void setNodes(List<ServiceTaskNode> nodes) {
        this.nodes = nodes;
    }

    public List<ServiceMaterialReference> getMaterials() {
        return materials;
    }

    public void setMaterials(List<ServiceMaterialReference> materials) {
        this.materials = materials;
    }
}
