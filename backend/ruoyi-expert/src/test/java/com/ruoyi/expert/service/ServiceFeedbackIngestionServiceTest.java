package com.ruoyi.expert.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.ruoyi.expert.domain.ExpertProfileUpdateSuggestion;
import com.ruoyi.expert.domain.ExpertRiskReview;
import com.ruoyi.expert.domain.ExpertServiceEvidence;
import com.ruoyi.expert.domain.ServiceFeedback.OrderFeedback;
import com.ruoyi.expert.domain.ServiceFeedback.ProfileFeedback;
import com.ruoyi.expert.domain.ServiceFeedback.ProfileRating;
import com.ruoyi.expert.mapper.ExpertServiceEvidenceMapper;

@ExtendWith(MockitoExtension.class)
class ServiceFeedbackIngestionServiceTest
{
    @Mock
    private ServiceFeedbackService feedbackService;

    @Mock
    private ExpertServiceEvidenceMapper evidenceMapper;

    @Mock
    private ExpertProfileUpdateService profileUpdateService;

    @Mock
    private ExpertRiskReviewService riskReviewService;

    @InjectMocks
    private ServiceFeedbackIngestionService ingestionService;

    @Test
    void createsProfileAndRiskSuggestionsFromEffectiveRating()
    {
        ProfileRating rating = new ProfileRating(
                "RATING-1", "ORDER-1", 7L, "BUSINESS", "BASE-CREDIT-V1",
                "SERVICE_COMPLIANCE", "规范与保密合规", 1,
                "PERF_COMPLETION_CREDIT", "按约交付", 2,
                "材料交接缺少清单", -1, true,
                LocalDateTime.of(2026, 11, 26, 10, 0));
        when(feedbackService.profileFeedback(106L)).thenReturn(
                new ProfileFeedback(106L, List.of(
                        new OrderFeedback("ORDER-1", -1, 1,
                                List.of(rating)))));
        ExpertServiceEvidence evidence = new ExpertServiceEvidence();
        evidence.setEvidenceId(50L);
        evidence.setSourceEventId("RATING-1");
        when(evidenceMapper.selectServiceEvidenceBySourceEventId("RATING-1"))
                .thenReturn(evidence);
        ExpertProfileUpdateSuggestion suggestion =
                new ExpertProfileUpdateSuggestion();
        suggestion.setSuggestionId(70L);
        when(profileUpdateService.generate(evidence)).thenReturn(suggestion);
        when(riskReviewService.createFromServiceRating(106L, rating))
                .thenReturn(new ExpertRiskReview());

        Map<String, Object> result = ingestionService.synchronizeExpert(106L);

        assertEquals(1, result.get("ratingCount"));
        assertEquals(1, result.get("profileSuggestionCount"));
        assertEquals(1, result.get("riskSuggestionCount"));
        verify(evidenceMapper).updateServiceEvidenceStatus(50L, "SUGGESTED");
        verify(riskReviewService).createFromServiceRating(106L, rating);
    }
}
