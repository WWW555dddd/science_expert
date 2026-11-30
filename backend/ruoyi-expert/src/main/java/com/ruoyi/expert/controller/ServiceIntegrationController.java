package com.ruoyi.expert.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.domain.ServiceTaskRequests.ConfirmedAssignment;
import com.ruoyi.expert.service.ServiceTaskService;

@RestController
@RequestMapping("/expert/service/integration")
public class ServiceIntegrationController {
    private final ServiceTaskService tasks;

    public ServiceIntegrationController(ServiceTaskService tasks) {
        this.tasks = tasks;
    }

    @PostMapping("/assignment-events")
    @PreAuthorize("@ss.hasPermi('expert:service:assignment:sync')")
    public AjaxResult assignment(@RequestBody ConfirmedAssignment input) {
        return AjaxResult.success((Object) tasks.receiveAssignmentEvent(input));
    }

}
