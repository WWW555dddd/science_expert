package com.ruoyi.expert.integration;

import com.ruoyi.expert.domain.ServiceCoordination.ReportEvent;

/** 由完成来源认证的报告适配器调用，组织标识取自该来源的可信授权范围。 */
public interface ServiceReportEventReceiver
{
    void receiveReport(String orderId, Long sourceOrganizationId, ReportEvent event);
}
