package com.ruoyi.expert.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.expert.domain.ExpertProfile;
import com.ruoyi.expert.domain.ExpertRiskReview;
import com.ruoyi.expert.domain.ExpertRiskReviewAction;
import com.ruoyi.expert.domain.ExpertServiceEvidence;
import com.ruoyi.expert.domain.ServiceFeedback.ProfileRating;
import com.ruoyi.expert.mapper.ExpertPlatformMapper;
import com.ruoyi.expert.mapper.ExpertRiskReviewMapper;
import com.ruoyi.expert.mapper.ServiceFeedbackMapper;

@ExtendWith(MockitoExtension.class)
class ExpertRiskReviewServiceTest
{
    @Mock
    private ExpertRiskReviewMapper riskMapper;

    @Mock
    private ExpertPlatformMapper platformMapper;

    @Mock
    private ServiceFeedbackMapper feedbackMapper;

    @Mock
    private ExpertCreditService creditService;

    @InjectMocks
    private ExpertRiskReviewService riskReviewService;

    @Test
    void createsRiskReviewFromNegativeEvaluationEvidence()
    {
        ExpertProfile profile = new ExpertProfile();
        profile.setUserId(12L);
        ExpertServiceEvidence evidence = new ExpertServiceEvidence();
        evidence.setEvidenceId(7L);
        evidence.setSourceEventId("EVENT-RISK-1");
        evidence.setUserId(12L);
        evidence.setEvidenceType("EVALUATION");
        evidence.setSourceSystem("business");
        evidence.setSourceKind("EXTERNAL");
        evidence.setOccurredAt("2026-11-19 10:00:00");
        evidence.setTitle("服务评价");
        evidence.setSummary("需求方不满意，并正式投诉服务逾期");
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(profile);
        when(riskMapper.selectBySource("EVENT-RISK-1", "LOW_EVALUATION"))
                .thenReturn(null);
        doAnswer(invocation -> {
            ExpertRiskReview risk = invocation.getArgument(0);
            risk.setRiskId(20L);
            return 1;
        }).when(riskMapper).insertRisk(any(ExpertRiskReview.class));

        ExpertRiskReview risk = riskReviewService.createFromEvidence(evidence);

        assertEquals(20L, risk.getRiskId());
        assertEquals("LOW_EVALUATION", risk.getRiskType());
        assertEquals("OPEN", risk.getStatus());
    }

    @Test
    void returnsAcknowledgedRiskAlertsForCurrentExpert()
    {
        ExpertRiskReview risk = new ExpertRiskReview();
        risk.setRiskId(20L);
        risk.setUserId(12L);
        risk.setStatus("ACKNOWLEDGED");
        when(riskMapper.selectAcknowledgedByUserId(12L, 20))
                .thenReturn(List.of(risk));

        List<Map<String, Object>> alerts =
                riskReviewService.acknowledgedForExpert(12L);

        assertEquals(1, alerts.size());
        assertEquals(20L, alerts.get(0).get("riskId"));
        assertEquals("ACKNOWLEDGED", risk.getStatus());
        verify(riskMapper).selectAcknowledgedByUserId(12L, 20);
    }

    @Test
    void createsRiskSuggestionFromRealLowScoreRating()
    {
        ExpertProfile profile = new ExpertProfile();
        profile.setUserId(12L);
        ProfileRating rating = new ProfileRating(
                "RATING-1", "ORDER-1", 8L, "BUSINESS", "BASE-CREDIT-V1",
                "SERVICE_COMPLIANCE", "规范与保密合规", 1,
                "PERF_COMPLETION_CREDIT", "按约交付", 2,
                "材料交接缺少清单，约定周二的报告周四才交。", -1, true,
                java.time.LocalDateTime.of(2026, 11, 26, 10, 0));
        when(platformMapper.selectProfileByUserId(12L)).thenReturn(profile);
        when(riskMapper.selectBySource("RATING-1", "LOW_EVALUATION"))
                .thenReturn(null);
        doAnswer(invocation -> {
            ExpertRiskReview risk = invocation.getArgument(0);
            risk.setRiskId(30L);
            return 1;
        }).when(riskMapper).insertRisk(any(ExpertRiskReview.class));
        when(riskMapper.selectById(30L)).thenReturn(new ExpertRiskReview());

        riskReviewService.createFromServiceRating(12L, rating);

        org.mockito.ArgumentCaptor<ExpertRiskReview> captor =
                org.mockito.ArgumentCaptor.forClass(ExpertRiskReview.class);
        verify(riskMapper).insertRisk(captor.capture());
        assertEquals(-1, captor.getValue().getCreditDelta());
        assertEquals("HIGH", captor.getValue().getSeverity());
        assertEquals("EXTERNAL", captor.getValue().getSourceKind());
        assertEquals("service-feedback", captor.getValue().getSourceSystem());
    }

    @Test
    void blocksRecordingRiskWhenSourceEvaluationWasOverturned()
    {
        ExpertRiskReview risk = serviceRatingRisk("RATING-REVOKED");
        ExpertRiskReviewAction action = acknowledgeAction();
        when(riskMapper.selectByIdForUpdate(40L)).thenReturn(risk);
        when(feedbackMapper.selectRatingStatusForUpdate("RATING-REVOKED"))
                .thenReturn("OVERTURNED");

        ServiceException error = assertThrows(ServiceException.class,
                () -> riskReviewService.review(40L, action, new LoginUser()));

        assertTrue(error.getMessage().contains("原工单评价已撤销"));
        verify(riskMapper, never()).resolveRisk(
                any(), any(), any(), any(), any(), any());
        verify(creditService, never()).deductForRisk(any(), any());
    }

    @Test
    void acknowledgesRiskWhenSourceEvaluationIsStillEffective()
    {
        ExpertRiskReview risk = serviceRatingRisk("RATING-APPEALED");
        ExpertRiskReviewAction action = acknowledgeAction();
        LoginUser reviewer = new LoginUser();
        reviewer.setUserId(1L);
        SysUser user = new SysUser();
        user.setUserName("reviewer");
        reviewer.setUser(user);
        when(riskMapper.selectByIdForUpdate(40L)).thenReturn(risk);
        when(feedbackMapper.selectRatingStatusForUpdate("RATING-APPEALED"))
                .thenReturn("APPEALED");
        when(riskMapper.resolveRisk(40L, "ACKNOWLEDGED", 0, 1L,
                "reviewer", null)).thenReturn(1);
        ExpertRiskReview resolved = serviceRatingRisk("RATING-APPEALED");
        resolved.setStatus("ACKNOWLEDGED");
        when(riskMapper.selectById(40L)).thenReturn(resolved);
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("afterScore", 98);
        when(creditService.deductForRisk(risk, reviewer)).thenReturn(change);

        Map<String, Object> result =
                riskReviewService.review(40L, action, reviewer);

        assertEquals(change, result.get("creditChange"));
        verify(creditService).deductForRisk(risk, reviewer);
    }

    @Test
    void cancelsOpenRiskWhenSourceEvaluationIsRevoked()
    {
        String comment = "来源工单评价申诉成立，评价已撤销；申诉处理依据：评价依据不成立";
        when(riskMapper.cancelOpenServiceRatingRisks(
                "RATING-REVOKED", 9L, "credit_manager", comment)).thenReturn(1);

        int changed = riskReviewService.cancelOpenForRevokedRating(
                "RATING-REVOKED", 9L, "credit_manager", "评价依据不成立");

        assertEquals(1, changed);
        verify(riskMapper).cancelOpenServiceRatingRisks(
                "RATING-REVOKED", 9L, "credit_manager", comment);
    }

    private static ExpertRiskReview serviceRatingRisk(String ratingId)
    {
        ExpertRiskReview risk = new ExpertRiskReview();
        risk.setRiskId(40L);
        risk.setRiskType("LOW_EVALUATION");
        risk.setSourceSystem("service-feedback");
        risk.setSourceEventId(ratingId);
        risk.setStatus("OPEN");
        risk.setVersion(0);
        return risk;
    }

    private static ExpertRiskReviewAction acknowledgeAction()
    {
        ExpertRiskReviewAction action = new ExpertRiskReviewAction();
        action.setAction("ACKNOWLEDGE");
        action.setVersion(0);
        return action;
    }
}
