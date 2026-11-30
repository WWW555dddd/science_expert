package com.ruoyi.expert.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.domain.ServiceFeedback.*;
import com.ruoyi.expert.service.ServiceFeedbackService;
import com.ruoyi.expert.service.ServiceFeedbackIngestionService;

@RestController
@PreAuthorize("@ss.hasPermi('expert:service:view')")
@RequestMapping("/expert/service")
public class ServiceFeedbackController {
    private final ServiceFeedbackService service;
    private final ServiceFeedbackIngestionService ingestionService;

    public ServiceFeedbackController(ServiceFeedbackService service,
            ServiceFeedbackIngestionService ingestionService) {
        this.service = service;
        this.ingestionService = ingestionService;
    }

    @PostMapping("/tasks/{order}/result-reply")
    public AjaxResult reply(@PathVariable String order, @RequestBody Decision input) {
        service.replyToReturn(order, input);
        return AjaxResult.success();
    }

    @PostMapping("/tasks/{order}/feedback/service-evidence")
    public AjaxResult noService(@PathVariable String order, @RequestBody Applicability input) {
        service.markNoService(order, input);
        return AjaxResult.success();
    }

    @GetMapping("/credit-rules")
    @PreAuthorize("@ss.hasPermi('expert:service:rule:manage')")
    public AjaxResult versions() {
        return AjaxResult.success(service.versions());
    }

    @PostMapping("/credit-rules")
    @PreAuthorize("@ss.hasPermi('expert:service:rule:manage')")
    public AjaxResult publishRule(@RequestBody com.ruoyi.expert.domain.ServiceFeedback.Rule rule) {
        service.publishRule(rule);
        return AjaxResult.success();
    }

    @GetMapping("/credits/{expertId}")
    @PreAuthorize("@ss.hasPermi('expert:service:credit:read')")
    public AjaxResult creditSummary(@PathVariable String expertId) {
        return AjaxResult.success(service.creditSummary(expertId));
    }

    @GetMapping("/{orderId}/feedback")
    public AjaxResult overview(@PathVariable String orderId) {
        return AjaxResult.success(service.overview(orderId));
    }

    @GetMapping("/profile-feedback/{userId}")
    @PreAuthorize("@ss.hasPermi('expert:service:profile:read')")
    public AjaxResult profileFeedback(@PathVariable long userId) {
        return AjaxResult.success(service.profileFeedback(userId));
    }

    @PostMapping("/profile-feedback/{userId}/sync")
    @PreAuthorize("@ss.hasAnyPermi('expert:profile-update:review,expert:risk-review:review')")
    public AjaxResult synchronizeExpert(@PathVariable Long userId) {
        return AjaxResult.success(ingestionService.synchronizeExpert(userId));
    }

    @PostMapping("/profile-feedback/sync")
    @PreAuthorize("@ss.hasAnyPermi('expert:profile-update:review,expert:risk-review:review')")
    public AjaxResult synchronizeOrganization() {
        return AjaxResult.success(ingestionService.synchronizeCurrentOrganization());
    }

    @PostMapping("/{orderId}/feedback/results")
    public AjaxResult decide(@PathVariable String orderId, @RequestBody Decision input) {
        service.decide(orderId, input);
        return AjaxResult.success();
    }

    @PostMapping("/{orderId}/feedback/ratings")
    public AjaxResult rate(@PathVariable String orderId, @RequestBody Rating input) {
        return AjaxResult.success((Object) service.rate(orderId, input));
    }

    @PostMapping("/{orderId}/feedback/ratings/{id}/review")
    public AjaxResult review(@PathVariable String orderId, @PathVariable String id, @RequestBody Decision input) {
        service.review(orderId, id, input);
        return AjaxResult.success();
    }

    @PostMapping("/{orderId}/feedback/ratings/{id}/appeals")
    public AjaxResult appeal(@PathVariable String orderId, @PathVariable String id, @RequestBody Note input) {
        service.appeal(orderId, id, input);
        return AjaxResult.success();
    }

    @PostMapping("/{orderId}/feedback/ratings/{id}/appeal-decision")
    public AjaxResult resolve(@PathVariable String orderId, @PathVariable String id, @RequestBody Decision input) {
        service.resolve(orderId, id, input);
        return AjaxResult.success();
    }

}
