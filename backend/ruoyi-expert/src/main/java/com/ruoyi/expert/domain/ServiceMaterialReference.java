package com.ruoyi.expert.domain;

import java.time.LocalDateTime;

/**
 * 公共文件服务中不可变文件版本的业务引用，不保存二进制内容。
 */
public class ServiceMaterialReference
{
    private Long materialRefId;
    private String orderId;
    private String nodeCode;
    private String fileId;
    private String fileVersion;
    private String contentHash;
    private Long submittedBy;
    private LocalDateTime submittedTime;

    public Long getMaterialRefId()
    {
        return materialRefId;
    }

    public void setMaterialRefId(Long materialRefId)
    {
        this.materialRefId = materialRefId;
    }

    public String getOrderId()
    {
        return orderId;
    }

    public void setOrderId(String orderId)
    {
        this.orderId = orderId;
    }

    public String getNodeCode()
    {
        return nodeCode;
    }

    public void setNodeCode(String nodeCode)
    {
        this.nodeCode = nodeCode;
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

    public Long getSubmittedBy()
    {
        return submittedBy;
    }

    public void setSubmittedBy(Long submittedBy)
    {
        this.submittedBy = submittedBy;
    }

    public LocalDateTime getSubmittedTime()
    {
        return submittedTime;
    }

    public void setSubmittedTime(LocalDateTime submittedTime)
    {
        this.submittedTime = submittedTime;
    }
}
