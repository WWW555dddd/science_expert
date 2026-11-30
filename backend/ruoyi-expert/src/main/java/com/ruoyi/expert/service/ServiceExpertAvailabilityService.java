package com.ruoyi.expert.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.expert.domain.ExpertProfile;
import com.ruoyi.expert.domain.ExpertSchedule;
import com.ruoyi.expert.domain.ExpertUnavailablePeriod;
import com.ruoyi.expert.mapper.ExpertPlatformMapper;

/**
 * 按任务时段计算可接单专家。
 */
@Service
public class ServiceExpertAvailabilityService
{
    private static final DateTimeFormatter DATETIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate db;
    private final ExpertPlatformMapper platformMapper;

    public ServiceExpertAvailabilityService(JdbcTemplate db, ExpertPlatformMapper platformMapper)
    {
        this.db = db;
        this.platformMapper = platformMapper;
    }

    public List<Map<String, Object>> available(Long organizationId, String serviceStart,
            String serviceEnd, String excludePreparationId)
    {
        return candidates(organizationId, serviceStart, serviceEnd, excludePreparationId, false);
    }

    public List<Map<String, Object>> availableForDates(Long organizationId, String serviceStartDate,
            String serviceEndDate, String excludePreparationId)
    {
        return candidatesForDates(organizationId, serviceStartDate, serviceEndDate,
                excludePreparationId, false);
    }

    List<Map<String, Object>> candidates(Long organizationId, String serviceStart,
            String serviceEnd, String excludePreparationId, boolean includeUnavailable)
    {
        LocalDateTime start = parseRequired(serviceStart, "任务开始时间");
        LocalDateTime end = parseRequired(serviceEnd, "任务结束时间");
        require(start.isBefore(end), "任务结束时间必须晚于开始时间");
        List<Map<String, Object>> result = new ArrayList<>();
        for (var row : baseCandidates(organizationId)) {
            String reason = profileReason((String) row.get("review_status"), (String) row.get("service_status"));
            if (reason == null) {
                reason = scheduleReason(((Number) row.get("user_id")).longValue(), start, end, excludePreparationId, null);
            }
            if (includeUnavailable || reason == null) {
                row.put("available", reason == null);
                row.put("availabilityReason", reason);
                result.add(row);
            }
        }
        return result;
    }

    List<Map<String, Object>> candidatesForDates(Long organizationId, String serviceStartDate,
            String serviceEndDate, String excludePreparationId, boolean includeUnavailable)
    {
        LocalDate start = parseRequiredDate(serviceStartDate, "任务开始日期");
        LocalDate end = parseRequiredDate(serviceEndDate, "任务结束日期");
        require(!end.isBefore(start), "任务结束日期不能早于开始日期");
        List<Map<String, Object>> result = new ArrayList<>();
        for (var row : baseCandidates(organizationId)) {
            String reason = profileReason((String) row.get("review_status"), (String) row.get("service_status"));
            if (reason == null) {
                reason = dateScheduleReason(((Number) row.get("user_id")).longValue(), start, end,
                        excludePreparationId, null);
            }
            if (includeUnavailable || reason == null) {
                row.put("available", reason == null);
                row.put("availabilityReason", reason);
                result.add(row);
            }
        }
        return result;
    }

    private List<Map<String, Object>> baseCandidates(Long organizationId)
    {
        return db.queryForList("""
                select distinct u.user_id, p.service_status, p.review_status,
                       coalesce(nullif(trim(p.real_name), ''),
                                nullif(trim(u.nick_name), ''),
                                nullif(trim(u.user_name), ''),
                                concat('专家 ', u.user_id)) real_name,
                       coalesce(nullif((select concat('', max(a.approved_id))
                         from expert_approved a where a.user_id=u.user_id), ''),
                         concat('EXPERT-', u.user_id)) approved_id
                from sys_user u
                join sys_user_role ur on ur.user_id=u.user_id
                join sys_role r on r.role_id=ur.role_id
                left join expert_profile p on p.user_id=u.user_id and p.del_flag='0'
                where u.dept_id=?
                  and u.status='0' and u.del_flag='0'
                  and r.role_key='expert' and r.status='0' and r.del_flag='0'
                order by real_name, u.user_id
                """, organizationId);
    }

    public boolean isAvailable(Long userId, String serviceStart, String serviceEnd,
            String excludePreparationId)
    {
        return isAvailable(userId, parseRequired(serviceStart, "任务开始时间"),
                parseRequired(serviceEnd, "任务结束时间"), excludePreparationId);
    }

    public boolean isAvailableForDates(Long userId, String serviceStartDate, String serviceEndDate,
            String excludePreparationId)
    {
        return isAvailableForDates(userId, parseRequiredDate(serviceStartDate, "任务开始日期"),
                parseRequiredDate(serviceEndDate, "任务结束日期"), excludePreparationId);
    }

    public boolean isAvailableForDates(Long userId, LocalDate start, LocalDate end,
            String excludePreparationId)
    {
        return end != null && !end.isBefore(start)
                && unavailableReasonForDates(userId, start, end, excludePreparationId, null) == null;
    }

    public boolean isAvailable(Long userId, LocalDateTime start, LocalDateTime end,
            String excludePreparationId)
    {
        return unavailableReason(userId, start, end, excludePreparationId, null) == null;
    }

    String replacementReason(Long userId, String orderId, LocalDateTime plannedStart, LocalDateTime plannedEnd,
            LocalDateTime now) {
        LocalDateTime start = plannedStart != null && plannedStart.isAfter(now) ? plannedStart : now;
        return unavailableReason(userId, start, plannedEnd, null, orderId);
    }

    private String unavailableReason(Long userId, LocalDateTime start, LocalDateTime end,
            String excludePreparationId, String excludeOrderId) {
        if (userId == null || start == null || end == null || !start.isBefore(end)) {
            return "没有有效的剩余服务时段";
        }
        ExpertProfile profile = platformMapper.selectProfileByUserId(userId);
        if (profile == null) {
            return "缺少专家档案";
        }
        String reason = profileReason(profile.getReviewStatus(), profile.getServiceStatus());
        return reason != null ? reason : scheduleReason(userId, start, end, excludePreparationId, excludeOrderId);
    }

    private String unavailableReasonForDates(Long userId, LocalDate start, LocalDate end,
            String excludePreparationId, String excludeOrderId) {
        if (userId == null || start == null || end == null || end.isBefore(start)) {
            return "没有有效的服务日期";
        }
        ExpertProfile profile = platformMapper.selectProfileByUserId(userId);
        if (profile == null) {
            return "缺少专家档案";
        }
        String reason = profileReason(profile.getReviewStatus(), profile.getServiceStatus());
        return reason != null ? reason
                : dateScheduleReason(userId, start, end, excludePreparationId, excludeOrderId);
    }

    private static String profileReason(String reviewStatus, String serviceStatus) {
        if (!"APPROVED".equals(reviewStatus)) {
            return "专家档案尚未通过认证";
        }
        return switch (serviceStatus == null ? "" : serviceStatus) {
            case "AVAILABLE" -> null;
            case "PAUSED", "LIMITED" -> "暂停接单";
            case "CREDIT_BLOCKED" -> "信誉禁止接单";
            case "EXITED" -> "已退出专家库";
            default -> "当前状态不可接单";
        };
    }

    private String scheduleReason(Long userId, LocalDateTime start, LocalDateTime end,
            String excludePreparationId, String excludeOrderId) {
        List<ExpertSchedule> schedules = platformMapper.selectScheduleByUserId(userId);
        if (!schedulesCover(schedules, start, end)) {
            return "不在常规服务时段";
        }
        List<ExpertUnavailablePeriod> unavailable =
                platformMapper.selectUnavailablePeriodsByUserId(userId);
        if (unavailable.stream().anyMatch(item -> overlaps(item.getStartTime(), item.getEndTime(), start, end))) {
            return "与临时不可用时段冲突";
        }
        Integer orderConflicts = db.queryForObject("""
                select count(*)
                from expert_service_order o
                join expert_service_member m on m.order_id=o.order_id
                where m.user_id=?
                  and m.member_status='ACTIVE'
                  and m.responsibility in ('LEAD_EXPERT', 'COLLABORATOR')
                  and o.execution_status not in ('TERMINATED', 'ARCHIVED', 'TERMINATED_ARCHIVED')
                  and o.planned_start < ?
                  and o.planned_end > ?
                  and (? is null or o.order_id<>?)
                """, Integer.class, userId, end.format(DATETIME_FORMAT), start.format(DATETIME_FORMAT),
                excludeOrderId, excludeOrderId);
        if (orderConflicts != null && orderConflicts > 0) {
            return "该时段已有工单";
        }
        Integer replacements = db.queryForObject("""
                select count(*) from expert_service_replacement_invitation i
                join expert_service_order o on o.order_id=i.order_id
                join expert_service_coordination c on c.case_id=i.case_id
                where i.user_id=? and i.cancelled_at is null and i.effective_at is null
                  and o.execution_status in ('WAIT_CONFIRM','IN_PROGRESS')
                  and ((c.case_status='INVITED' and i.reply_status='PENDING' and i.expires_at>current_timestamp)
                    or (c.case_status in ('PROPOSED','CONFIRMING') and i.reply_status='ACCEPTED'))
                  and o.planned_start < ? and o.planned_end > ? and (? is null or o.order_id<>?)
                """, Integer.class, userId, end, start, excludeOrderId, excludeOrderId);
        if (replacements != null && replacements > 0) {
            return "该时段已有其他接续邀请";
        }
        List<String> snapshots = db.queryForList("""
                select i.snapshot
                from expert_service_preparation_invitation i
                join expert_service_preparation p on p.preparation_id=i.preparation_id
                where i.user_id=?
                  and i.cancelled_at is null
                  and i.reply_status in ('PENDING', 'ACCEPTED')
                  and p.order_id is null
                  and p.status='APPROVED'
                  and (? is null or p.preparation_id<>?)
                """, String.class, userId, excludePreparationId, excludePreparationId);
        for (String value : snapshots) {
            JSONObject snapshot = JSON.parseObject(value);
            if (snapshot != null && overlaps(snapshot.getLocalDateTime("plannedStart"),
                    snapshot.getLocalDateTime("plannedEnd"), start, end)) {
                return "该时段已有其他邀请";
            }
        }
        return null;
    }

    private String dateScheduleReason(Long userId, LocalDate start, LocalDate end,
            String excludePreparationId, String excludeOrderId) {
        List<ExpertSchedule> schedules = platformMapper.selectScheduleByUserId(userId);
        List<ExpertUnavailablePeriod> unavailable =
                platformMapper.selectUnavailablePeriodsByUserId(userId);
        LocalDateTime rangeStart = start.atStartOfDay();
        LocalDateTime rangeEnd = end.plusDays(1).atStartOfDay();
        List<Range> orders = db.query("""
                select date_format(o.planned_start, '%Y-%m-%d %H:%i:%s') start_time,
                       date_format(o.planned_end, '%Y-%m-%d %H:%i:%s') end_time
                from expert_service_order o
                join expert_service_member m on m.order_id=o.order_id
                where m.user_id=?
                  and m.member_status='ACTIVE'
                  and m.responsibility in ('LEAD_EXPERT', 'COLLABORATOR')
                  and o.execution_status not in ('TERMINATED', 'ARCHIVED', 'TERMINATED_ARCHIVED')
                  and o.planned_start < ?
                  and o.planned_end > ?
                  and (? is null or o.order_id<>?)
                """, (rs, rowNum) -> new Range(
                        parseOptional(rs.getString("start_time")),
                        parseOptional(rs.getString("end_time"))),
                userId, rangeEnd, rangeStart, excludeOrderId, excludeOrderId).stream()
                .filter(range -> range.start() != null && range.end() != null)
                .toList();
        List<String> snapshots = db.queryForList("""
                select i.snapshot
                from expert_service_preparation_invitation i
                join expert_service_preparation p on p.preparation_id=i.preparation_id
                where i.user_id=?
                  and i.cancelled_at is null
                  and i.reply_status in ('PENDING', 'ACCEPTED')
                  and p.order_id is null
                  and p.status='APPROVED'
                  and (? is null or p.preparation_id<>?)
                """, String.class, userId, excludePreparationId, excludePreparationId);
        List<Range> invitations = snapshots.stream()
                .map(JSON::parseObject)
                .filter(Objects::nonNull)
                .map(snapshot -> new Range(snapshot.getLocalDateTime("plannedStart"),
                        snapshot.getLocalDateTime("plannedEnd")))
                .filter(range -> range.start() != null && range.end() != null)
                .toList();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            LocalDateTime dayStart = date.atStartOfDay();
            LocalDateTime dayEnd = date.plusDays(1).atStartOfDay();
            List<Range> windows = new ArrayList<>();
            for (ExpertSchedule schedule : schedules) {
                if (schedule.getWeekday() == null
                        || schedule.getWeekday() != date.getDayOfWeek().getValue()
                        || !effectiveOn(schedule.getEffectiveFrom(), date)) {
                    continue;
                }
                LocalTime rangeStartTime = parseTime(schedule.getStartTime());
                LocalTime rangeEndTime = parseTime(schedule.getEndTime());
                if (rangeStartTime != null && rangeEndTime != null && rangeEndTime.isAfter(rangeStartTime)) {
                    windows.add(new Range(date.atTime(rangeStartTime), date.atTime(rangeEndTime)));
                }
            }
            windows = mergeRanges(windows);
            if (windows.isEmpty()) {
                return date + " 不在常规服务时段";
            }
            for (ExpertUnavailablePeriod period : unavailable) {
                LocalDateTime blockedStart = parseOptional(period.getStartTime());
                LocalDateTime blockedEnd = parseOptional(period.getEndTime());
                if (blockedStart != null && blockedEnd != null) {
                    windows = subtract(windows, blockedStart, blockedEnd, dayStart, dayEnd);
                }
            }
            for (Range order : orders) {
                windows = subtract(windows, order.start(), order.end(), dayStart, dayEnd);
            }
            for (Range invitation : invitations) {
                windows = subtract(windows, invitation.start(), invitation.end(), dayStart, dayEnd);
            }
            if (windows.isEmpty()) {
                return date + " 没有可用服务时段";
            }
        }
        return null;
    }

    private static List<Range> mergeRanges(List<Range> ranges)
    {
        ranges.sort(Comparator.comparing(Range::start));
        List<Range> merged = new ArrayList<>();
        for (Range range : ranges) {
            if (merged.isEmpty() || range.start().isAfter(merged.getLast().end())) {
                merged.add(range);
            } else if (range.end().isAfter(merged.getLast().end())) {
                Range previous = merged.removeLast();
                merged.add(new Range(previous.start(), range.end()));
            }
        }
        return merged;
    }

    private static List<Range> subtract(List<Range> ranges, LocalDateTime blockedStart,
            LocalDateTime blockedEnd, LocalDateTime dayStart, LocalDateTime dayEnd)
    {
        List<Range> result = new ArrayList<>();
        for (Range range : ranges) {
            if (!blockedStart.isBefore(range.end()) || !blockedEnd.isAfter(range.start())) {
                result.add(range);
                continue;
            }
            if (range.start().isBefore(blockedStart)) {
                result.add(new Range(range.start(), blockedStart));
            }
            if (range.end().isAfter(blockedEnd)) {
                result.add(new Range(blockedEnd, range.end()));
            }
        }
        return result.stream()
                .filter(range -> range.start().isBefore(range.end()))
                .filter(range -> range.end().isAfter(dayStart) && range.start().isBefore(dayEnd))
                .toList();
    }

    private static boolean schedulesCover(List<ExpertSchedule> schedules,
            LocalDateTime start, LocalDateTime end)
    {
        LocalDateTime cursor = start;
        while (cursor.isBefore(end)) {
            LocalDate date = cursor.toLocalDate();
            LocalDateTime dayEnd = date.plusDays(1).atStartOfDay();
            if (end.isBefore(dayEnd)) {
                dayEnd = end;
            }
            List<Range> ranges = new ArrayList<>();
            for (ExpertSchedule schedule : schedules) {
                if (schedule.getWeekday() == null
                        || schedule.getWeekday() != date.getDayOfWeek().getValue()
                        || !effectiveOn(schedule.getEffectiveFrom(), date)) {
                    continue;
                }
                LocalTime rangeStart = parseTime(schedule.getStartTime());
                LocalTime rangeEnd = parseTime(schedule.getEndTime());
                if (rangeStart != null && rangeEnd != null && rangeEnd.isAfter(rangeStart)) {
                    ranges.add(new Range(date.atTime(rangeStart), date.atTime(rangeEnd)));
                }
            }
            ranges.sort(Comparator.comparing(Range::start));
            LocalDateTime coveredUntil = cursor;
            for (Range range : ranges) {
                if (!range.end().isAfter(coveredUntil)) {
                    continue;
                }
                if (range.start().isAfter(coveredUntil)) {
                    break;
                }
                coveredUntil = range.end();
                if (!coveredUntil.isBefore(dayEnd)) {
                    break;
                }
            }
            if (coveredUntil.isBefore(dayEnd)) {
                return false;
            }
            cursor = dayEnd;
        }
        return true;
    }

    private static boolean effectiveOn(String value, LocalDate date)
    {
        if (StringUtils.isEmpty(value)) {
            return true;
        }
        try {
            return !date.isBefore(LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value));
        }
        catch (DateTimeParseException ex) {
            return false;
        }
    }

    private static boolean overlaps(String startValue, String endValue,
            LocalDateTime requestedStart, LocalDateTime requestedEnd)
    {
        LocalDateTime start = parseOptional(startValue);
        LocalDateTime end = parseOptional(endValue);
        return start != null && end != null && start.isBefore(requestedEnd) && end.isAfter(requestedStart);
    }

    private static boolean overlaps(LocalDateTime start, LocalDateTime end,
            LocalDateTime requestedStart, LocalDateTime requestedEnd)
    {
        return start != null && end != null && start.isBefore(requestedEnd) && end.isAfter(requestedStart);
    }

    private static LocalDateTime parseRequired(String value, String field)
    {
        LocalDateTime parsed = parseOptional(value);
        if (parsed == null) {
            throw new ServiceException(field + "格式不正确");
        }
        return parsed;
    }

    private static LocalDate parseRequiredDate(String value, String field)
    {
        if (StringUtils.isNotEmpty(value)) {
            String normalized = value.trim().replace('T', ' ');
            try {
                return LocalDate.parse(normalized.substring(0, Math.min(10, normalized.length())));
            }
            catch (DateTimeParseException ignored)
            {
                // Continue to the user-facing validation below.
            }
        }
        throw new ServiceException(field + "格式不正确");
    }

    private static LocalDateTime parseOptional(String value)
    {
        if (StringUtils.isEmpty(value)) {
            return null;
        }
        String normalized = value.trim().replace('T', ' ');
        for (String pattern : List.of("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")) {
            try {
                return LocalDateTime.parse(normalized, DateTimeFormatter.ofPattern(pattern));
            }
            catch (DateTimeParseException ignored) {
                // Try the next supported shape.
            }
        }
        return null;
    }

    private static LocalTime parseTime(String value)
    {
        if (StringUtils.isEmpty(value)) {
            return null;
        }
        try {
            return LocalTime.parse(value);
        }
        catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static void require(boolean condition, String message)
    {
        if (!condition) {
            throw new ServiceException(message);
        }
    }

    private record Range(LocalDateTime start, LocalDateTime end)
    {
    }
}
