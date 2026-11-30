package com.ruoyi.expert.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.domain.ServiceCoordination.*;
import com.ruoyi.expert.service.ServiceCoordinationService;

@RestController
@PreAuthorize("@ss.hasPermi('expert:service:view')")
@RequestMapping("/expert/service/{orderId}/coordination")
public class ServiceCoordinationController {
    private final ServiceCoordinationService service;
    @org.springframework.beans.factory.annotation.Autowired
    private com.ruoyi.expert.service.WorkflowIssueService issues;
    @org.springframework.beans.factory.annotation.Autowired
    private com.ruoyi.expert.service.ServiceTaskService tasks;

    public ServiceCoordinationController(ServiceCoordinationService service) {
        this.service = service;
    }

    @GetMapping
    public AjaxResult overview(@PathVariable String orderId) {
        var overview = service.overview(orderId);
        var task = tasks.requireSection(orderId, "coordination");
        return AjaxResult.success(java.util.Map.of("reports", overview.reports(), "cases", overview.cases(),
                "reminders", overview.reminders(),
                "localArrangement", service.localArrangement(), "manifest", service.manifest(orderId), "issues",
                issues.issues(task), "canManage", tasks.hasDuty(task, "BUSINESS"), "canApply",
                issues.canApply(task)));
    }

    @PostMapping("/cases")
    public AjaxResult verify(@PathVariable String orderId, @RequestBody Evidence evidence) {
        return AjaxResult.success(service.verify(orderId, evidence));
    }

    @PostMapping("/cases/{id}/continue")
    public AjaxResult resume(@PathVariable String orderId, @PathVariable String id,
            @RequestBody Continuation input) {
        return AjaxResult.success(service.resume(orderId, id, input));
    }

    @PostMapping("/cases/{id}/request")
    public AjaxResult request(@PathVariable String orderId, @PathVariable String id) {
        service.prepareReplacement(orderId, id);
        return AjaxResult.success(service.requestReplacement(orderId, id));
    }

    @PostMapping("/cases/{id}/handoff")
    public AjaxResult handoff(@PathVariable String orderId, @PathVariable String id, @RequestBody Handoff input) {
        var c = service.confirmSelectedPlan(orderId, id, input);
        return AjaxResult.success("CONFIRMING".equals(c.status()) ? service.handoff(orderId, id, input.note()) : c);
    }

    @GetMapping("/successors")
    public AjaxResult successors(@PathVariable String orderId) {
        return AjaxResult.success(service.successorChoices(orderId));
    }

    @PostMapping("/cases/{id}/invite")
    public AjaxResult invite(@PathVariable String orderId, @PathVariable String id, @RequestBody Successor in) {
        return AjaxResult.success(service.invite(orderId, id, in.userId()));
    }

    @PostMapping("/cases/{id}/cancel")
    public AjaxResult cancel(@PathVariable String orderId, @PathVariable String id) {
        return AjaxResult.success(service.cancelReplacement(orderId, id));
    }

}
