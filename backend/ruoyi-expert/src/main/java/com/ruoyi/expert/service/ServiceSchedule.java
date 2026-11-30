package com.ruoyi.expert.service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceTaskRequests;

/** Shared execution-plan bounds. Historical receipts do not require future dates. */
final class ServiceSchedule {
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
    }

    static boolean expired(LocalDateTime end, LocalDateTime now) {
        return end != null && !end.isAfter(now);
    }

    static void period(LocalDateTime start, LocalDateTime end, boolean required) {
        if (required && (start == null || end == null))
            throw new ServiceException("请填写服务计划开始和结束时间");
        if (start != null && end != null && !end.isAfter(start))
            throw new ServiceException("服务计划结束必须晚于服务计划开始");
    }

    static void active(LocalDateTime end, LocalDateTime now) {
        if (end == null || expired(end, now))
            throw new ServiceException("服务计划已过期，请经办调整时间并重新邀请专家");
    }

    static void node(ServiceTaskRequests.Node node, LocalDateTime start, LocalDateTime end, boolean required,
            LocalDateTime futureOf) {
        if (node == null)
            throw new ServiceException("请填写执行节点");
        String name = node.getNodeName() == null || node.getNodeName().isBlank() ? node.getNodeCode()
                : node.getNodeName();
        String label = "节点「" + (name == null ? "未命名" : name) + "」";
        LocalDateTime deadline = node.getPlannedEnd();
        if (deadline == null) {
            if (required)
                throw new ServiceException(label + "请填写节点截止时间");
            return;
        }
        if (start == null || end == null)
            throw new ServiceException(label + "设置截止时间前，请先填写完整的服务计划时间");
        if (deadline.isBefore(start) || deadline.isAfter(end))
            throw new ServiceException(
                    label + "截止时间须在 " + start.format(DISPLAY) + " 至 " + end.format(DISPLAY) + " 之间");
        if (futureOf != null && !deadline.isAfter(futureOf))
            throw new ServiceException(label + "截止时间必须晚于当前时间，请重新安排");
    }
}
