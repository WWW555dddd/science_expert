package com.ruoyi.expert.domain;

import java.time.LocalDate;
import com.ruoyi.common.exception.ServiceException;

/** Shared list filters. Dates refer to the creation time of the demand or work order. */
public record ServiceSearch(String keyword, String status, String serviceType, String location,
        LocalDate fromDate, LocalDate toDate, Integer pageNum, Integer pageSize) {
    public ServiceSearch {
        keyword = clean(keyword);
        status = clean(status);
        serviceType = clean(serviceType);
        location = clean(location);
        pageNum = pageNum == null ? 1 : pageNum;
        pageSize = pageSize == null ? 20 : pageSize;
        if (pageNum < 1 || pageNum > 1000000 || pageSize < 1 || pageSize > 100 ||
                (fromDate != null && toDate != null && fromDate.isAfter(toDate)))
            throw new ServiceException("请核对日期范围和分页参数");
    }

    private static String clean(String value) {
        if (value == null || value.isBlank())
            return null;
        if (value.length() > 255)
            throw new ServiceException("筛选值过长");
        return value.trim();
    }
}
