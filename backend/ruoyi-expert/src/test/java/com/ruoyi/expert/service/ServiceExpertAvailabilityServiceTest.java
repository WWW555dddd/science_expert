package com.ruoyi.expert.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ServiceCoordination.CaseRecord;
import com.ruoyi.expert.domain.ServiceCoordination.InvitationDecision;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ExpertProfile;
import com.ruoyi.expert.domain.ExpertSchedule;
import com.ruoyi.expert.mapper.ExpertPlatformMapper;
import com.ruoyi.expert.mapper.ServiceCoordinationMapper;
import com.ruoyi.expert.mapper.ServiceTaskMapper;

@ExtendWith(MockitoExtension.class)
class ServiceExpertAvailabilityServiceTest
{
    @Mock
    private JdbcTemplate db;

    @Mock
    private ExpertPlatformMapper platformMapper;

    @InjectMocks
    private ServiceExpertAvailabilityService availabilityService;

    @Test
    void dispatchOptionsDistinguishPausedExpertsFromOccupiedExperts() {
        Map<String, Object> paused = new HashMap<>(Map.of("user_id", 11L, "review_status", "APPROVED", "service_status", "PAUSED"));
        Map<String, Object> busy = new HashMap<>(Map.of("user_id", 12L, "review_status", "APPROVED", "service_status", "AVAILABLE"));
        when(db.queryForList(anyString(), eq(7L))).thenReturn(List.of(paused, busy));
        when(platformMapper.selectScheduleByUserId(12L)).thenReturn(List.of(mondaySchedule()));
        when(db.queryForObject(contains("join expert_service_member"), eq(Integer.class), any(), any(), any(), any(), any())).thenReturn(1);

        var options = availabilityService.candidates(7L, periodStart().toString(), periodEnd().toString(), null, true);
        assertEquals(List.of("暂停接单", "该时段已有工单"), options.stream().map(o -> o.get("availabilityReason")).toList());
        assertTrue(options.stream().allMatch(o -> Boolean.FALSE.equals(o.get("available"))));
        assertTrue(availabilityService.available(7L, periodStart().toString(), periodEnd().toString(), null).isEmpty());
    }

    @Test
    void pausedOrCreditBlockedExpertIsNotAvailable()
    {
        ExpertProfile profile = approvedProfile();
        profile.setServiceStatus("CREDIT_BLOCKED");
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(profile);

        assertFalse(availabilityService.isAvailable(12L, periodStart(), periodEnd(), null));
        verify(platformMapper, never()).selectScheduleByUserId(12L);
    }

    @Test
    void availableExpertMustBeCoveredByRegularScheduleAndHaveNoTasks()
    {
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(approvedProfile());
        when(platformMapper.selectScheduleByUserId(12L)).thenReturn(List.of(mondaySchedule()));
        when(platformMapper.selectUnavailablePeriodsByUserId(12L)).thenReturn(List.of());
        when(db.queryForList(anyString(), eq(String.class), any(), any(), any()))
                .thenReturn(List.of());

        assertTrue(availabilityService.isAvailable(12L, periodStart(), periodEnd(), "PREP-1"));
    }

    @Test
    void crossDayDatesUseEachDaysRegularWorkingHours()
    {
        ExpertSchedule monday = schedule(1, "09:00", "17:00");
        ExpertSchedule tuesday = schedule(2, "09:00", "17:00");
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(approvedProfile());
        when(platformMapper.selectScheduleByUserId(12L)).thenReturn(List.of(monday, tuesday));
        when(platformMapper.selectUnavailablePeriodsByUserId(12L)).thenReturn(List.of());
        when(db.query(contains("from expert_service_order"),
                any(RowMapper.class), any(), any(), any(), any(), any()))
                .thenReturn(List.of());
        when(db.queryForList(contains("select i.snapshot"),
                eq(String.class), any(), any(), any()))
                .thenReturn(List.of());

        assertTrue(availabilityService.isAvailableForDates(
                12L, "2026-11-30", "2026-12-01", "PREP-1"));
    }

    @Test
    void crossDayDatesRejectAnExpertMissingAnySelectedDate()
    {
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(approvedProfile());
        when(platformMapper.selectScheduleByUserId(12L))
                .thenReturn(List.of(schedule(1, "09:00", "17:00")));
        when(platformMapper.selectUnavailablePeriodsByUserId(12L)).thenReturn(List.of());
        when(db.query(contains("from expert_service_order"),
                any(RowMapper.class), any(), any(), any(), any(), any()))
                .thenReturn(List.of());
        when(db.queryForList(contains("select i.snapshot"),
                eq(String.class), any(), any(), any()))
                .thenReturn(List.of());

        assertFalse(availabilityService.isAvailableForDates(
                12L, "2026-11-30", "2026-12-01", "PREP-1"));
    }

    @Test
    void overlappingServiceOrderMakesExpertUnavailable()
    {
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(approvedProfile());
        when(platformMapper.selectScheduleByUserId(12L)).thenReturn(List.of(mondaySchedule()));
        when(platformMapper.selectUnavailablePeriodsByUserId(12L)).thenReturn(List.of());
        when(db.queryForObject(contains("join expert_service_member"), eq(Integer.class), any(), any(), any(), any(), any())).thenReturn(1);

        assertFalse(availabilityService.isAvailable(12L, periodStart(), periodEnd(), "PREP-1"));
    }

    @Test
    void replacementUsesRemainingTimeAndExcludesOnlyItsOwnOrder() {
        var source = new SingleConnectionDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", true);
        try {
            var jdbc = new JdbcTemplate(source);
            jdbc.execute("create table expert_service_order(order_id varchar, execution_status varchar, planned_start timestamp, planned_end timestamp)");
            jdbc.execute("create table expert_service_member(order_id varchar, user_id bigint, member_status varchar, responsibility varchar)");
            jdbc.execute("create table expert_service_preparation(preparation_id varchar, order_id varchar, status varchar)");
            jdbc.execute("create table expert_service_preparation_invitation(preparation_id varchar, user_id bigint, reply_status varchar, cancelled_at timestamp, snapshot varchar)");
            jdbc.execute("create table expert_service_coordination(case_id varchar, case_status varchar)");
            jdbc.execute("create table expert_service_replacement_invitation(case_id varchar, order_id varchar, user_id bigint, cancelled_at timestamp, effective_at timestamp, expires_at timestamp, reply_status varchar)");
            var service = new ServiceExpertAvailabilityService(jdbc, platformMapper);
            var now = periodStart();
            var originalStart = now.minusDays(1);
            var end = periodEnd();
            when(platformMapper.selectProfileByUserId(12L)).thenReturn(approvedProfile());
            when(platformMapper.selectScheduleByUserId(12L)).thenReturn(List.of(mondaySchedule()));
            jdbc.update("insert into expert_service_order values('own','IN_PROGRESS',?,?),('other','IN_PROGRESS',?,?)",
                    originalStart, end, now, end);
            jdbc.update("insert into expert_service_member values('own',12,'ACTIVE','COLLABORATOR')");
            assertNull(service.replacementReason(12L, "own", originalStart, end, now));
            assertFalse(service.isAvailable(12L, now, end, null));
            jdbc.update("insert into expert_service_member values('other',12,'ACTIVE','LEAD_EXPERT')");
            assertEquals("该时段已有工单", service.replacementReason(12L, "own", originalStart, end, now));
            jdbc.update("update expert_service_member set member_status='RETIRED' where order_id='other'");
            jdbc.update("insert into expert_service_coordination values('case','PROPOSED')");
            jdbc.update("insert into expert_service_replacement_invitation values('case','other',12,null,null,null,'ACCEPTED')");
            assertEquals("该时段已有其他接续邀请", service.replacementReason(12L, "own", originalStart, end, now));
            jdbc.update("update expert_service_replacement_invitation set cancelled_at=current_timestamp");
            assertNull(service.replacementReason(12L, "own", originalStart, end, now));
        } finally {
            source.destroy();
        }
    }

    @Test
    void pausedExpertCannotAcceptAReplacementButCanDeclineIt() {
        var cases = mock(ServiceCoordinationMapper.class);
        var orders = mock(ServiceTaskMapper.class);
        var actor = mock(ServiceOperator.class);
        when(actor.userId()).thenReturn(12L);
        when(actor.organizationId()).thenReturn(7L);
        when(cases.lockOrder("order")).thenReturn(7L);
        var issue = mock(CaseRecord.class);
        when(issue.status()).thenReturn("INVITED");
        when(cases.findCase("order", "case")).thenReturn(issue);
        when(cases.requestPayload("case")).thenReturn("{\"requestId\":\"request\"}");
        var order = new ServiceTask();
        order.setExecutionStatus("IN_PROGRESS");
        order.setPlannedEnd(periodEnd());
        when(orders.selectById("order")).thenReturn(order);
        var clock = java.time.Clock.fixed(periodStart().toInstant(java.time.ZoneOffset.UTC), java.time.ZoneOffset.UTC);
        var store = new WorkflowStore(db, Optional.of(clock));
        var coordination = new ServiceCoordinationService(cases, orders, mock(ServiceTaskService.class), actor, new LocalServiceArrangement(store));
        ReflectionTestUtils.setField(coordination, "workflowStore", store);
        ReflectionTestUtils.setField(coordination, "availability", availabilityService);
        coordination.consent = mock(ServiceInvitationConsent.class);
        when(db.queryForList(contains("select * from expert_service_replacement_invitation"), eq("order"), eq("inv"), eq(12L)))
                .thenReturn(List.of(Map.of("case_id","case", "request_id","request", "reply_status","PENDING", "expert_id","peer")));
        when(db.queryForObject(contains("expires_at<=?"), eq(Integer.class), eq("inv"), eq(periodStart()))).thenReturn(0);
        when(db.query(eq(ServicePreparationService.EXPERTS), any(org.springframework.jdbc.core.RowMapper.class), eq(7L), eq("expert")))
                .thenReturn(List.of(Map.of("userId",12L, "expertId","peer")));
        var profile = approvedProfile();
        profile.setServiceStatus("PAUSED");
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(profile);

        var failure = assertThrows(ServiceException.class, () -> coordination.replyInvitation("order", "inv", new InvitationDecision(true, "")));
        assertTrue(failure.getMessage().contains("暂停接单"));
        verify(coordination.consent, never()).accept(any(), anyString());
        coordination.replyInvitation("order", "inv", new InvitationDecision(false, "无法参加"));
        verify(db).update(contains("set reply_status="), eq("DECLINED"), eq("无法参加"), eq(periodStart()), eq("inv"));
    }

    private static LocalDateTime periodStart()
    {
        return LocalDateTime.of(2026, 11, 30, 10, 0);
    }

    private static LocalDateTime periodEnd()
    {
        return LocalDateTime.of(2026, 11, 30, 11, 0);
    }

    private static ExpertProfile approvedProfile()
    {
        ExpertProfile profile = new ExpertProfile();
        profile.setUserId(12L);
        profile.setReviewStatus("APPROVED");
        profile.setServiceStatus("AVAILABLE");
        return profile;
    }

    private static ExpertSchedule mondaySchedule()
    {
        return schedule(1, "09:00", "12:00");
    }

    private static ExpertSchedule schedule(int weekday, String start, String end)
    {
        ExpertSchedule schedule = new ExpertSchedule();
        schedule.setWeekday(weekday);
        schedule.setStartTime(start);
        schedule.setEndTime(end);
        schedule.setEffectiveFrom("2026-01-01");
        return schedule;
    }
}
