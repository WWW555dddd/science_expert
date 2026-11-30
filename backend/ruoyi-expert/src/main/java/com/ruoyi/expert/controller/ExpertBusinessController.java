package com.ruoyi.expert.controller;

import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.expert.service.ExpertBusinessService;

/**
 * 业务经办人员专家查询工作台。
 */
@RestController
@RequestMapping("/expert/business")
public class ExpertBusinessController extends BaseController
{
    @Autowired
    private ExpertBusinessService businessService;

    @PreAuthorize("@ss.hasPermi('expert:business:view')")
    @GetMapping("/experts")
    public TableDataInfo experts(String keyword, String realName, String organization,
            String serviceStatus)
    {
        startPage();
        Map<String, Object> query = new HashMap<>();
        query.put("keyword", keyword);
        query.put("realName", realName);
        query.put("organization", organization);
        query.put("serviceStatus", serviceStatus);
        return getDataTable(businessService.listExperts(query));
    }

    @PreAuthorize("@ss.hasPermi('expert:business:view')")
    @GetMapping("/experts/{userId}")
    public AjaxResult expertDetail(@PathVariable Long userId)
    {
        return success(businessService.expertDetail(userId));
    }

}
