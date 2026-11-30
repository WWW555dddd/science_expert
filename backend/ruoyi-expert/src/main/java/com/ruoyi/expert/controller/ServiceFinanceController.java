package com.ruoyi.expert.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.domain.ServiceFinance.*;
import com.ruoyi.expert.service.ServiceFinanceService;

@RestController
@RequestMapping("/expert/service")
@PreAuthorize("@ss.hasPermi('expert:service:view')")
public class ServiceFinanceController
{
    private final ServiceFinanceService finance;

    public ServiceFinanceController(ServiceFinanceService finance)
    {
        this.finance = finance;
    }

    /** Shared, read-only cost preview for scheduling clients. */
    @PostMapping("/estimates")
    public AjaxResult estimate(@RequestBody EstimateInput input) {
        return AjaxResult.success(finance.estimate(input));
    }

    @GetMapping("/standards")
    @PreAuthorize("@ss.hasPermi('expert:service:standard:manage')")
    public AjaxResult versions() { return AjaxResult.success(finance.versions()); }

    @PostMapping("/standards")
    @PreAuthorize("@ss.hasPermi('expert:service:standard:manage')")
    public AjaxResult standard(@RequestBody ServiceFinanceService.StandardInput input) {
        finance.publishStandard(input);
        return AjaxResult.success();
    }

    @GetMapping("/tasks/{orderId}/finance")
    public AjaxResult details(@PathVariable String orderId)
    {
        return AjaxResult.success(finance.details(orderId));
    }

    @PostMapping("/tasks/{orderId}/budgets")
    public AjaxResult budget(@PathVariable String orderId, @RequestBody BudgetInput input)
    {
        return AjaxResult.success("已提交预算调整", finance.requestBudget(orderId, input));
    }

    @PostMapping("/tasks/{orderId}/budgets/{id}/review")
    public AjaxResult reviewBudget(@PathVariable String orderId, @PathVariable String id,
            @RequestBody Decision input)
    {
        finance.reviewBudget(orderId, id, input);
        return AjaxResult.success();
    }

    @PostMapping("/tasks/{orderId}/expenses")
    public AjaxResult submit(@PathVariable String orderId, @RequestBody ClaimInput input)
    {
        return AjaxResult.success("费用已申报", finance.submit(orderId, input));
    }

    @PostMapping("/tasks/{orderId}/expenses/{id}/precheck")
    public AjaxResult precheck(@PathVariable String orderId, @PathVariable String id, @RequestBody Decision input)
    {
        finance.review(orderId, id, input, false);
        return AjaxResult.success();
    }

    @PostMapping("/tasks/{orderId}/expenses/{id}/review")
    public AjaxResult review(@PathVariable String orderId, @PathVariable String id, @RequestBody Decision input)
    {
        finance.review(orderId, id, input, true);
        return AjaxResult.success();
    }

}
