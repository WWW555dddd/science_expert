package com.ruoyi.expert.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 服务工单写入命令。
 */
public final class ServiceTaskRequests
{
    private ServiceTaskRequests()
    {
    }

    public static class ConfirmedAssignment
    {
        private String eventId;
        private String taskId;
        private String dispatchId;
        private String scheduleId;
        private String divisionVersion;
        private Long organizationId;
        private String demandVersion;
        private String demandContent;
        public String getDemandVersion() { return demandVersion; }
        public void setDemandVersion(String version) { demandVersion = version; }
        public String getDemandContent() { return demandContent; }
        public void setDemandContent(String content) { demandContent = content; }

        private String serviceType;
        private String serviceScope;
        private String serviceLocation;
        private LocalDateTime plannedStart;
        private LocalDateTime plannedEnd;
        private BigDecimal approvedBudget;
        private List<Member> members;
        private List<Node> nodes;

        public String getEventId()
        {
            return eventId;
        }

        public void setEventId(String eventId)
        {
            this.eventId = eventId;
        }

        public String getTaskId()
        {
            return taskId;
        }

        public void setTaskId(String taskId)
        {
            this.taskId = taskId;
        }

        public String getDispatchId()
        {
            return dispatchId;
        }

        public void setDispatchId(String dispatchId)
        {
            this.dispatchId = dispatchId;
        }

        public String getScheduleId()
        {
            return scheduleId;
        }

        public void setScheduleId(String scheduleId)
        {
            this.scheduleId = scheduleId;
        }

        public String getDivisionVersion()
        {
            return divisionVersion;
        }

        public void setDivisionVersion(String divisionVersion)
        {
            this.divisionVersion = divisionVersion;
        }

        public Long getOrganizationId()
        {
            return organizationId;
        }

        public void setOrganizationId(Long organizationId)
        {
            this.organizationId = organizationId;
        }

        public String getServiceType()
        {
            return serviceType;
        }

        public void setServiceType(String serviceType)
        {
            this.serviceType = serviceType;
        }

        public String getServiceScope()
        {
            return serviceScope;
        }

        public void setServiceScope(String serviceScope)
        {
            this.serviceScope = serviceScope;
        }

        public String getServiceLocation()
        {
            return serviceLocation;
        }

        public void setServiceLocation(String serviceLocation)
        {
            this.serviceLocation = serviceLocation;
        }

        public LocalDateTime getPlannedStart()
        {
            return plannedStart;
        }

        public void setPlannedStart(LocalDateTime plannedStart)
        {
            this.plannedStart = plannedStart;
        }

        public LocalDateTime getPlannedEnd()
        {
            return plannedEnd;
        }

        public void setPlannedEnd(LocalDateTime plannedEnd)
        {
            this.plannedEnd = plannedEnd;
        }

        public BigDecimal getApprovedBudget()
        {
            return approvedBudget;
        }

        public void setApprovedBudget(BigDecimal approvedBudget)
        {
            this.approvedBudget = approvedBudget;
        }

        public List<Member> getMembers()
        {
            return members;
        }

        public void setMembers(List<Member> members)
        {
            this.members = members;
        }

        public List<Node> getNodes()
        {
            return nodes;
        }

        public void setNodes(List<Node> nodes)
        {
            this.nodes = nodes;
        }
    }

    public record ConsentReceipt(String payload, String signature) {
    }

    public static class Member
    {
        private ConsentReceipt consentReceipt;
        public ConsentReceipt getConsentReceipt() { return consentReceipt; }
        public void setConsentReceipt(ConsentReceipt receipt) { this.consentReceipt = receipt; }

        private Long userId;
        private String expertId;
        private String responsibility;

        public Long getUserId()
        {
            return userId;
        }

        public void setUserId(Long userId)
        {
            this.userId = userId;
        }

        public String getExpertId()
        {
            return expertId;
        }

        public void setExpertId(String expertId)
        {
            this.expertId = expertId;
        }

        public String getResponsibility()
        {
            return responsibility;
        }

        public void setResponsibility(String responsibility)
        {
            this.responsibility = responsibility;
        }
    }

    public static class Node
    {
        private String nodeCode;
        private String nodeName;
        private Long responsibleUserId;
        private java.util.List<Long> participantUserIds = java.util.List.of();

        public java.util.List<Long> getParticipantUserIds() { return participantUserIds; }

        public void setParticipantUserIds(java.util.List<Long> ids) {
            participantUserIds = ids == null ? java.util.List.of() : ids;
        }

        private LocalDateTime plannedEnd;

        public String getNodeCode()
        {
            return nodeCode;
        }

        public void setNodeCode(String nodeCode)
        {
            this.nodeCode = nodeCode;
        }

        public String getNodeName()
        {
            return nodeName;
        }

        public void setNodeName(String nodeName)
        {
            this.nodeName = nodeName;
        }

        public Long getResponsibleUserId()
        {
            return responsibleUserId;
        }

        public void setResponsibleUserId(Long responsibleUserId)
        {
            this.responsibleUserId = responsibleUserId;
        }

        public LocalDateTime getPlannedEnd()
        {
            return plannedEnd;
        }

        public void setPlannedEnd(LocalDateTime plannedEnd)
        {
            this.plannedEnd = plannedEnd;
        }
    }

    public static class ProgressUpdate
    {
        private String nodeCode;
        private Integer progressPercent;
        private String executionSummary;
        private String fileId;
        private String fileVersion;
        private String contentHash;

        public String getNodeCode()
        {
            return nodeCode;
        }

        public void setNodeCode(String nodeCode)
        {
            this.nodeCode = nodeCode;
        }

        public Integer getProgressPercent()
        {
            return progressPercent;
        }

        public void setProgressPercent(Integer progressPercent)
        {
            this.progressPercent = progressPercent;
        }

        public String getExecutionSummary()
        {
            return executionSummary;
        }

        public void setExecutionSummary(String executionSummary)
        {
            this.executionSummary = executionSummary;
        }

        public String getFileId()
        {
            return fileId;
        }

        public void setFileId(String fileId)
        {
            this.fileId = fileId;
        }

        public String getFileVersion()
        {
            return fileVersion;
        }

        public void setFileVersion(String fileVersion)
        {
            this.fileVersion = fileVersion;
        }

        public String getContentHash()
        {
            return contentHash;
        }

        public void setContentHash(String contentHash)
        {
            this.contentHash = contentHash;
        }
    }
}
