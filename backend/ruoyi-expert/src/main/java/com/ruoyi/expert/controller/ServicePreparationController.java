package com.ruoyi.expert.controller;

import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.domain.ServicePreparation.*;
import com.ruoyi.expert.service.ServicePreparationService;
import com.ruoyi.expert.service.ServicePreparationNumbers.NumberChanged;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/expert/service/preparations")
@PreAuthorize("@ss.hasPermi('expert:service:view')")
public class ServicePreparationController extends BaseController {
    private final ServicePreparationService service;

    public ServicePreparationController(ServicePreparationService service) {
        this.service = service;
    }

    @GetMapping
    public AjaxResult list(com.ruoyi.expert.domain.ServiceSearch filter) {
        var page = service.search(filter);
        var response = success(page.get("rows"));
        response.put("total", page.get("total"));
        return response;
    }

    @GetMapping("/options")
    public AjaxResult options() {
        return success(service.options());
    }

    @GetMapping("/available-experts")
    public AjaxResult availableExperts(@RequestParam String serviceStart,
            @RequestParam String serviceEnd,
            @RequestParam(required = false) String preparationId,
            @RequestParam(defaultValue = "false") boolean includeUnavailable) {
        return success(service.availableExperts(serviceStart, serviceEnd, preparationId, includeUnavailable));
    }

    @GetMapping("/finance-queue-access")
    public AjaxResult financeQueueAccess() {
        return AjaxResult.success((Object) service.hasFinanceQueue());
    }

    @GetMapping("/next-number")
    public AjaxResult nextNumber() {
        return AjaxResult.success((Object) service.nextNumber());
    }

    @GetMapping("/invitations")
    public AjaxResult invitations() {
        return success(service.myInvitations());
    }

    @GetMapping("/order/{order}")
    public AjaxResult orderDetail(@PathVariable String order) {
        return success(service.orderDetail(order));
    }

    @GetMapping("/{id}")
    public AjaxResult detail(@PathVariable String id) {
        return success(service.detail(id));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public AjaxResult create(@RequestBody Source s) {
        return submit(s, List.of());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AjaxResult createWithFiles(@RequestPart("payload") Source s,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        return submit(s, files);
    }

    private AjaxResult submit(Source s, List<MultipartFile> files) {
        try {
            return AjaxResult.success((Object) service.create(s, files));
        } catch (NumberChanged ex) {
            return new AjaxResult(409, ex.getMessage(), java.util.Map.of("nextNumber", ex.getNextNumber()));
        }
    }

    @PostMapping("/{id}/invitations")
    public AjaxResult invite(@PathVariable String id, @RequestBody Draft a) {
        service.invite(id, a);
        return success();
    }

    @PostMapping("/{id}/invitations/{invitation}/reply")
    public AjaxResult reply(@PathVariable String id, @PathVariable String invitation,
            @RequestBody InvitationReply r) {
        service.replyInvitation(id, invitation, r);
        return success();
    }

    @PostMapping("/{id}/invitations/{invitation}/cancel")
    public AjaxResult cancel(@PathVariable String id, @PathVariable String invitation,
            @RequestBody InvitationCancel c) {
        service.cancelInvitation(id, invitation, c);
        return success();
    }

    @PostMapping("/{id}/intake")
    public AjaxResult intake(@PathVariable String id, @RequestBody Intake decision) {
        service.intake(id, decision);
        return success();
    }

    @PostMapping("/{id}/staffing")
    public AjaxResult staffing(@PathVariable String id, @RequestBody Staff selection) {
        return AjaxResult.success((Object) service.staffing(id, selection));
    }

    @PostMapping("/{id}/return-demand")
    public AjaxResult returnDemand(@PathVariable String id, @RequestBody ReturnDemand change) {
        service.returnDemand(id, change);
        return success();
    }

    @GetMapping("/{id}/versions/{version}/attachments/{fileId}")
    public ResponseEntity<byte[]> attachment(@PathVariable String id, @PathVariable int version,
            @PathVariable String fileId) {
        var file = service.download(id, version, fileId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build()
                                .toString())
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(file.bytes());
    }

    @PostMapping(value = "/{id}/resubmit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AjaxResult resubmitWithFiles(@PathVariable String id, @RequestPart("payload") Resubmission change,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        service.resubmit(id, change, files);
        return success();
    }

    @PostMapping(value = "/{id}/resubmit", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AjaxResult resubmit(@PathVariable String id, @RequestBody Resubmission change) {
        service.resubmit(id, change);
        return success();
    }

    @PostMapping("/{id}/estimate")
    public AjaxResult estimate(@PathVariable String id, @RequestBody Arrangement arrangement) {
        return success(service.estimate(id, arrangement));
    }

    @PostMapping("/{id}/budget-revision")
    public AjaxResult reviseBudget(@PathVariable String id, @RequestBody BudgetRevision change) {
        service.reviseBudget(id, change);
        return success();
    }

    @PostMapping("/{id}/budget")
    public AjaxResult budget(@PathVariable String id, @RequestBody Budget b) {
        service.submit(id, b);
        return success();
    }

    @PostMapping("/{id}/review")
    public AjaxResult review(@PathVariable String id, @RequestBody Review r) {
        service.review(id, r);
        return success();
    }

    @PostMapping("/{id}/arrangement")
    public AjaxResult save(@PathVariable String id, @RequestBody Draft a) {
        service.save(id, a);
        return success();
    }

    @PostMapping("/{id}/confirm")
    public AjaxResult confirm(@PathVariable String id, @RequestBody Draft a) {
        return AjaxResult.success((Object) service.confirm(id, a));
    }
}
