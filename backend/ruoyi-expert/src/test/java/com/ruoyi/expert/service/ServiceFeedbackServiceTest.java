package com.ruoyi.expert.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import com.ruoyi.expert.domain.ServiceFeedback.Decision;
import com.ruoyi.expert.domain.ServiceFeedback.ProfileFeedback;
import com.ruoyi.expert.domain.ServiceFeedback.ProfileRating;
import com.ruoyi.expert.domain.ServiceFeedback.RatingRow;
import com.ruoyi.expert.domain.ServiceTask;
import com.ruoyi.expert.domain.ServiceTaskMember;
import com.ruoyi.expert.mapper.ServiceFeedbackMapper;

@ExtendWith(MockitoExtension.class)
class ServiceFeedbackServiceTest
{
    @Mock
    private ServiceFeedbackMapper feedbackMapper;

    @Mock
    private ServiceTaskService tasks;

    @Mock
    private ServiceOperator operator;

    @Mock
    private EvaluationEligibility evaluation;

    @Mock
    private ExpertRiskReviewService riskReviewService;

    @Test
    void groupsEffectiveRatingsByOrderAndAggregatesCreditAndWarnings()
    {
        when(operator.organizationId()).thenReturn(100L);
        when(feedbackMapper.profileRatings(100L, 106L)).thenReturn(List.of(
                row("R1", "O1", 1, 2, -1, true),
                row("R2", "O1", 4, 5, 2, false),
                row("R3", "O2", 1, 3, -1, false)));
        ServiceFeedbackService feedbackService = new ServiceFeedbackService(
                feedbackMapper, tasks, operator, riskReviewService);

        ProfileFeedback feedback = feedbackService.profileFeedback(106L);

        assertEquals(106L, feedback.userId());
        assertEquals(2, feedback.orders().size());
        assertEquals("O1", feedback.orders().get(0).orderId());
        assertEquals(1, feedback.orders().get(0).creditDelta());
        assertEquals(1, feedback.orders().get(0).warnings());
        assertEquals(1.5, feedback.orders().get(0).ratings().get(0)
                .getOverallStars());
        assertEquals(-1, feedback.orders().get(1).creditDelta());
        assertEquals(0, feedback.orders().get(1).warnings());
    }

    @Test
    void overturningAppealCancelsOpenRisk()
    {
        ServiceTask task = new ServiceTask();
        task.setOrderId("O1");
        task.setExecutionStatus("COMPLETED");
        ServiceTaskMember manager = new ServiceTaskMember();
        manager.setUserId(74006L);
        manager.setResponsibility("CREDIT_MANAGER");
        manager.setMemberStatus("ACTIVE");
        task.setMembers(List.of(manager));
        when(tasks.settlementTask("O1")).thenReturn(task);
        when(operator.userId()).thenReturn(74006L);
        when(operator.username()).thenReturn("credit_manager");
        when(feedbackMapper.ratings("O1")).thenReturn(
                List.of(rating("R1", "APPEALED")),
                List.of(rating("R1", "OVERTURNED")));
        when(evaluation.requiredEvaluationsComplete(task)).thenReturn(true);
        ServiceFeedbackService feedbackService = new ServiceFeedbackService(
                feedbackMapper, tasks, operator, riskReviewService);
        ReflectionTestUtils.setField(feedbackService, "evaluation", evaluation);

        feedbackService.resolve("O1", "R1",
                new Decision("OVERTURNED", "评价依据不成立"));

        verify(riskReviewService).cancelOpenForRevokedRating(
                "R1", 74006L, "credit_manager", "评价依据不成立");
        verify(feedbackMapper).setRatingStatus("R1", "OVERTURNED");
        verify(feedbackMapper).updateOrder("O1", "REVIEWED");
    }

    private static ProfileRating row(String ratingId, String orderId,
            int firstScore, int secondScore, int delta, boolean warning)
    {
        return new ProfileRating(ratingId, orderId, 1L, "BUSINESS",
                "BASE-CREDIT-V1", "SERVICE_COMPLIANCE", "规范与保密合规",
                firstScore, "PERF_COMPLETION_CREDIT", "按约交付", secondScore,
                "评价依据", delta, warning,
                LocalDateTime.of(2026, 11, 26, 10, 0));
    }

    private static RatingRow rating(String ratingId, String status)
    {
        return new RatingRow(ratingId, "EXPERT-1", 107L, 108L, "BUSINESS",
                1, 2, "规范与保密合规", "按约交付", "评价依据",
                "BASE-CREDIT-V1", 3, 2, status,
                LocalDateTime.of(2026, 11, 25, 9, 30), 990001L,
                "SERVICE_COMPLIANCE", "PERF_COMPLETION_CREDIT");
    }
}
