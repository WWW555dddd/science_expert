package com.ruoyi.expert.domain;

import java.time.LocalDateTime;

/**
 * 已确认安排中的任务成员关系。
 */
public class ServiceTaskMember
{
    private Long memberId;
    private String orderId;
    private Long userId;
    private String displayName;
    private String expertId;
    private String responsibility;
    private String memberStatus;
    private String divisionVersion;
    private LocalDateTime joinedTime;
    private LocalDateTime confirmedTime;

    public LocalDateTime getConfirmedTime()
    {
        return confirmedTime;
    }

    public void setConfirmedTime(LocalDateTime confirmedTime)
    {
        this.confirmedTime = confirmedTime;
    }

    public Long getMemberId()
    {
        return memberId;
    }

    public void setMemberId(Long memberId)
    {
        this.memberId = memberId;
    }

    public String getOrderId()
    {
        return orderId;
    }

    public void setOrderId(String orderId)
    {
        this.orderId = orderId;
    }

    public Long getUserId()
    {
        return userId;
    }

    public void setUserId(Long userId)
    {
        this.userId = userId;
    }

    public String getDisplayName()
    {
        return displayName;
    }

    public void setDisplayName(String displayName)
    {
        this.displayName = displayName;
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

    public String getMemberStatus()
    {
        return memberStatus;
    }

    public void setMemberStatus(String memberStatus)
    {
        this.memberStatus = memberStatus;
    }

    public String getDivisionVersion()
    {
        return divisionVersion;
    }

    public void setDivisionVersion(String divisionVersion)
    {
        this.divisionVersion = divisionVersion;
    }

    public LocalDateTime getJoinedTime()
    {
        return joinedTime;
    }

    public void setJoinedTime(LocalDateTime joinedTime)
    {
        this.joinedTime = joinedTime;
    }
}
