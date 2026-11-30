package com.ruoyi.expert.controller;

import java.nio.charset.StandardCharsets;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.service.ServiceNodePlan;
import com.ruoyi.expert.service.ServiceInvitationConsent;
import com.ruoyi.expert.service.ServiceInvitationConsent.Kind;

@RestController
@RequestMapping("/expert/service")
@PreAuthorize("@ss.hasPermi('expert:service:view')")
public class ServiceExecutionController {
    private final ServiceNodePlan plans;
    private final ServiceInvitationConsent consent;

    public ServiceExecutionController(ServiceNodePlan plans, ServiceInvitationConsent consent) {
        this.plans = plans;
        this.consent = consent;
    }

    @GetMapping("/tasks/{order}/node-plan")
    public AjaxResult plan(@PathVariable String order) {
        return AjaxResult.success(plans.view(order));
    }

    @PostMapping("/tasks/{order}/node-plan")
    public AjaxResult confirmPlan(@PathVariable String order,@RequestBody ServiceNodePlan.Submission input) {
        plans.confirm(order,input);
        return AjaxResult.success();
    }

    @PutMapping("/tasks/{order}/node-plan/draft")
    public AjaxResult draft(@PathVariable String order, @RequestBody ServiceNodePlan.Submission input) {
        plans.saveDraft(order,input);
        return AjaxResult.success();
    }

    @PostMapping("/tasks/{order}/node-plan/supplements")
    public AjaxResult supplement(@PathVariable String order, @RequestBody com.ruoyi.expert.domain.ServiceTaskRequests.Node node) {
        plans.supplement(order,node);
        return AjaxResult.success();
    }

    @PostMapping("/tasks/{order}/node-plan/{code}/cancel")
    public AjaxResult cancel(@PathVariable String order,@PathVariable String code,@RequestBody ServiceNodePlan.Cancellation input) {
        plans.cancel(order,code,input);
        return AjaxResult.success();
    }

    @GetMapping("/invitation-consent/external")
    public AjaxResult external() {
        return AjaxResult.success(consent.externalPending());
    }

    @PostMapping("/invitation-consent/EXTERNAL/{id}/confirm")
    public AjaxResult confirmExternal(@PathVariable String id) {
        consent.confirmExternal(id);
        return AjaxResult.success();
    }

    @GetMapping("/invitation-consent/{kind}/{id}")
    public AjaxResult summary(@PathVariable Kind kind,@PathVariable String id) {
        return AjaxResult.success(consent.summary(kind,id));
    }

    @PostMapping("/invitation-consent/{kind}/{id}/sign")
    public AjaxResult sign(@PathVariable Kind kind,@PathVariable String id,@RequestBody ServiceInvitationConsent.Signature input) {
        consent.sign(kind,id,input);
        return AjaxResult.success();
    }

    @PostMapping("/invitation-consent/{kind}/{id}/open")
    public AjaxResult open(@PathVariable Kind kind,@PathVariable String id) {
        return AjaxResult.success(consent.open(kind,id));
    }

    @GetMapping("/invitation-consent/{kind}/{id}/attachments/{file}")
    public ResponseEntity<byte[]> attachment(@PathVariable Kind kind,@PathVariable String id,@PathVariable String file) {
        var download=consent.attachment(kind,id,file);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(download.name(),StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noStore()).body(download.bytes());
    }
}
