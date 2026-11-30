package com.ruoyi.expert.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.expert.domain.ServiceFinance.ReceiptInput;
import com.ruoyi.expert.service.ServiceFinanceReceiptService;

@RestController
@RequestMapping("/expert/service/integration/finance")
@PreAuthorize("@ss.hasPermi('expert:service:finance:sync')")
public class ServiceFinanceIntegrationController {
    private final ServiceFinanceReceiptService receipts;

    public ServiceFinanceIntegrationController(ServiceFinanceReceiptService receipts) {
        this.receipts = receipts;
    }

    @GetMapping("/payables")
    public AjaxResult payables(@RequestParam(defaultValue="0") long after,
            @RequestParam(defaultValue="100") int limit) {
        return AjaxResult.success(receipts.pending(after, limit));
    }

    @PostMapping("/receipts")
    public AjaxResult receive(@RequestBody ReceiptInput input) {
        receipts.receive(input);
        return AjaxResult.success();
    }
}
