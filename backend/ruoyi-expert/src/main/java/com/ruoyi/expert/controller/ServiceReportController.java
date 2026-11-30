package com.ruoyi.expert.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceCoordination.ReportEvent;
import com.ruoyi.expert.integration.ServiceReportEventReceiver;
import com.ruoyi.expert.service.ServiceOperator;
import com.ruoyi.expert.service.ServiceReportService;

@RestController
@RequestMapping("/expert/service")
public class ServiceReportController {
    private final ServiceReportService reports;
    private final ServiceReportEventReceiver receiver;
    private final ServiceOperator operator;

    public ServiceReportController(ServiceReportService reports, ServiceReportEventReceiver receiver,
            ServiceOperator operator) {
        this.reports = reports;
        this.receiver = receiver;
        this.operator = operator;
    }

    @PreAuthorize("@ss.hasPermi('expert:service:view')")
    @GetMapping({ "/tasks/{order}/reports", "/tasks/{order}/documents/external-result" })
    public AjaxResult history(@PathVariable String order) {
        return AjaxResult.success(reports.history(order));
    }

    @PreAuthorize("@ss.hasPermi('expert:service:view')")
    @PostMapping("/tasks/{order}/reports/submit")
    public AjaxResult submit(@PathVariable String order, @RequestBody ServiceReportService.Submit input) {
        reports.submit(order, input);
        return AjaxResult.success();
    }

    @PreAuthorize("@ss.hasPermi('expert:service:view')")
    @PostMapping("/tasks/{order}/reports/review")
    public AjaxResult review(@PathVariable String order, @RequestBody ServiceReportService.Review input) {
        reports.review(order, input);
        return AjaxResult.success();
    }

    @PreAuthorize("@ss.hasPermi('expert:service:report:sync')")
    @PostMapping("/integration/orders/{order}/report-events")
    public AjaxResult receive(@PathVariable String order, @RequestBody ReportEvent event) {
        if (!operator.permissions().contains("expert:service:report:sync"))
            throw new ServiceException("仅授权接口账号可同步报告事件", 403);
        receiver.receiveReport(order, operator.organizationId(), event);
        return AjaxResult.success();
    }
}
