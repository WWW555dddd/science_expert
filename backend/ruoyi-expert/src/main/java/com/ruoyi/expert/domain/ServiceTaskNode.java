package com.ruoyi.expert.domain;

import java.time.LocalDateTime;

public class ServiceTaskNode {
    private Long nodeId;
    private boolean paused;
    private boolean confirmationPending;

    public boolean isPaused() {
        return paused;
    }

    public boolean isConfirmationPending() {
        return confirmationPending;
    }

    public void setPaused(boolean value) {
        paused = value;
    }

    public void setConfirmationPending(boolean value) {
        confirmationPending = value;
    }

    private String orderId;
    private String nodeCode;
    private String nodeName;
    private Long responsibleUserId;
    private java.util.List<Long> participantUserIds = java.util.List.of();

    public java.util.List<Long> getParticipantUserIds() { return participantUserIds; }

    public void setParticipantUserIds(java.util.List<Long> ids) {
        participantUserIds = ids == null ? java.util.List.of() : ids;
    }

    private LocalDateTime plannedEnd;
    private Integer progressPercent;
    private String nodeStatus;
    private String latestSummary;
    private Integer version;

    public Long getNodeId() {
        return nodeId;
    }

    public void setNodeId(Long nodeId) {
        this.nodeId = nodeId;
    }

    public String getOrderId() {
        return orderId;
    }

    public void setOrderId(String orderId) {
        this.orderId = orderId;
    }

    public String getNodeCode() {
        return nodeCode;
    }

    public void setNodeCode(String nodeCode) {
        this.nodeCode = nodeCode;
    }

    public String getNodeName() {
        return nodeName;
    }

    public void setNodeName(String nodeName) {
        this.nodeName = nodeName;
    }

    public Long getResponsibleUserId() {
        return responsibleUserId;
    }

    public void setResponsibleUserId(Long responsibleUserId) {
        this.responsibleUserId = responsibleUserId;
    }

    public LocalDateTime getPlannedEnd() {
        return plannedEnd;
    }

    public void setPlannedEnd(LocalDateTime plannedEnd) {
        this.plannedEnd = plannedEnd;
    }

    public Integer getProgressPercent() {
        return progressPercent;
    }

    public void setProgressPercent(Integer progressPercent) {
        this.progressPercent = progressPercent;
    }

    public String getNodeStatus() {
        return nodeStatus;
    }

    public void setNodeStatus(String nodeStatus) {
        this.nodeStatus = nodeStatus;
    }

    public String getLatestSummary() {
        return latestSummary;
    }

    public void setLatestSummary(String latestSummary) {
        this.latestSummary = latestSummary;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }
}
