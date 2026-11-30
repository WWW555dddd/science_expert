package com.ruoyi.expert.integration;

/** 核对公共文件版本及调用人的任务授权。 */
public interface ServiceFilePort
{
    void verify(String fileId, String version, String hash, String orderId, Long userId);
}
