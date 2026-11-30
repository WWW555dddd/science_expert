package com.ruoyi.expert.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.expert.domain.ServiceTaskRequests;
import com.ruoyi.expert.service.ServiceOperator;
import com.ruoyi.expert.service.ServiceTaskService;

@RestController
@RequestMapping("/expert/service/tasks")
@PreAuthorize("@ss.hasPermi('expert:service:view')")
public class ServiceTaskController extends BaseController {
    private final ServiceTaskService tasks;
    private final ServiceOperator operator;

    public ServiceTaskController(ServiceTaskService tasks, ServiceOperator operator) {
        this.tasks = tasks;
        this.operator = operator;
    }

    @GetMapping
    public TableDataInfo list(com.ruoyi.expert.domain.ServiceSearch filter) {
        Long org = operator.organizationId();
        startPage();
        return getDataTable(tasks.listVisible(operator.userId(), org, filter));
    }

    @GetMapping("/{id}")
    public AjaxResult overview(@PathVariable String id) {
        return success(tasks.getDetail(id));
    }

    @PostMapping("/{id}/confirm")
    public AjaxResult confirm(@PathVariable String id) {
        return success(tasks.confirmExecution(id));
    }

    @PostMapping("/{id}/progress")
    public AjaxResult progress(@PathVariable String id, @RequestBody ServiceTaskRequests.ProgressUpdate progress) {
        return success(tasks.recordProgress(id, progress));
    }

    @PostMapping("/{id}/archive")
    public AjaxResult archive(@PathVariable String id) {
        return success(tasks.archive(id));
    }

    @GetMapping("/{id}/report-input")
    public AjaxResult reportInput(@PathVariable String id) {
        return success(tasks.reportInput(id));
    }
}
