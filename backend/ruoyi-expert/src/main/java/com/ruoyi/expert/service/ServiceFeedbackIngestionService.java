package com.ruoyi.expert.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.expert.domain.ExpertProfileUpdateSuggestion;
import com.ruoyi.expert.domain.ExpertRiskReview;
import com.ruoyi.expert.domain.ExpertServiceEvidence;
import com.ruoyi.expert.domain.ServiceFeedback.OrderFeedback;
import com.ruoyi.expert.domain.ServiceFeedback.ProfileFeedback;
import com.ruoyi.expert.domain.ServiceFeedback.ProfileRating;
import com.ruoyi.expert.mapper.ExpertServiceEvidenceMapper;

/**
 * 将真实工单评价转换为画像建议和风险建议。
 *
 * <p>原始评价仍以 ServiceFeedback 查询结果为准；本服务仅保存可审计的
 * 证据快照，并调用现有的 Agent、人工审核和信誉处理链路。</p>
 */
@Service
public class ServiceFeedbackIngestionService
{
    private static final Logger log =
            LoggerFactory.getLogger(ServiceFeedbackIngestionService.class);
    private static final DateTimeFormatter DATETIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private ServiceFeedbackService feedbackService;

    @Autowired
    private ExpertServiceEvidenceMapper evidenceMapper;

    @Autowired
    private ExpertProfileUpdateService profileUpdateService;

    @Autowired
    private ExpertRiskReviewService riskReviewService;

    @Transactional
    public Map<String, Object> synchronizeExpert(Long userId)
    {
        ProfileFeedback feedback = feedbackService.profileFeedback(userId);
        int ratingCount = 0;
        int createdEvidence = 0;
        int profileSuggestions = 0;
        int profileFailures = 0;
        int riskSuggestions = 0;
        int riskFailures = 0;
        for (OrderFeedback order : feedback.orders())
        {
            for (ProfileRating rating : order.ratings())
            {
                ratingCount++;
                ExpertServiceEvidence evidence;
                try
                {
                    InsertResult inserted = materializeEvidence(userId, rating);
                    evidence = inserted.evidence();
                    if (inserted.created())
                    {
                        createdEvidence++;
                    }
                }
                catch (Exception ex)
                {
                    profileFailures++;
                    log.warn("工单评价证据入库失败，ratingId={}，error={}",
                            rating.ratingId(), ex.getMessage());
                    continue;
                }
                try
                {
                    ExpertProfileUpdateSuggestion suggestion =
                            profileUpdateService.generate(evidence);
                    if (suggestion != null)
                    {
                        profileSuggestions++;
                        evidenceMapper.updateServiceEvidenceStatus(
                                evidence.getEvidenceId(), "SUGGESTED");
                    }
                }
                catch (Exception ex)
                {
                    profileFailures++;
                    log.warn("工单评价画像建议生成失败，ratingId={}，error={}",
                            rating.ratingId(), ex.getMessage());
                }
                if (rating.lowScoreWarning())
                {
                    try
                    {
                        ExpertRiskReview risk =
                                riskReviewService.createFromServiceRating(
                                        userId, rating);
                        if (risk != null)
                        {
                            riskSuggestions++;
                        }
                    }
                    catch (Exception ex)
                    {
                        riskFailures++;
                        log.warn("工单低分风险建议生成失败，ratingId={}，error={}",
                                rating.ratingId(), ex.getMessage());
                    }
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", userId);
        result.put("ratingCount", ratingCount);
        result.put("createdEvidence", createdEvidence);
        result.put("profileSuggestionCount", profileSuggestions);
        result.put("profileFailureCount", profileFailures);
        result.put("riskSuggestionCount", riskSuggestions);
        result.put("riskFailureCount", riskFailures);
        return result;
    }

    @Transactional
    public Map<String, Object> synchronizeCurrentOrganization()
    {
        List<Map<String, Object>> experts = new ArrayList<>();
        for (Long userId : feedbackService.expertIdsInCurrentOrganization())
        {
            experts.add(synchronizeExpert(userId));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("expertCount", experts.size());
        result.put("experts", experts);
        return result;
    }

    private InsertResult materializeEvidence(Long userId, ProfileRating rating)
    {
        ExpertServiceEvidence existing = evidenceMapper
                .selectServiceEvidenceBySourceEventId(rating.ratingId());
        if (existing != null)
        {
            return new InsertResult(existing, false);
        }
        String rawPayload = JSON.toJSONString(rating);
        ExpertServiceEvidence evidence = new ExpertServiceEvidence();
        evidence.setSourceEventId(rating.ratingId());
        evidence.setUserId(userId);
        evidence.setEvidenceType("EVALUATION");
        evidence.setExternalTaskId(rating.orderId());
        evidence.setSourceSystem("service-feedback");
        evidence.setSourceKind("EXTERNAL");
        evidence.setOccurredAt(rating.reviewedAt() == null
                ? LocalDateTime.now().format(DATETIME_FORMAT)
                : rating.reviewedAt().format(DATETIME_FORMAT));
        evidence.setTitle("工单履约评价");
        evidence.setSummary(evaluationSummary(rating));
        evidence.setRawPayload(rawPayload);
        evidence.setSourceDigest("rating:" + rating.ratingId());
        evidence.setProcessingStatus("RECEIVED");
        evidence.setReceivedBy(SecurityUtils.getUsername());
        evidence.setCreateBy(SecurityUtils.getUsername());
        evidenceMapper.insertServiceEvidence(evidence);
        return new InsertResult(evidence, true);
    }

    private static String evaluationSummary(ProfileRating rating)
    {
        String grounds = StringUtils.isEmpty(rating.grounds())
                ? "评价人未填写文字依据" : rating.grounds();
        return "工单 " + rating.orderId() + "，职责 " + safe(rating.duty())
                + "；" + safe(rating.firstDimension()) + " " + safe(rating.firstScore())
                + " 星，" + safe(rating.secondDimension()) + " "
                + safe(rating.secondScore()) + " 星，综合 "
                + String.format(java.util.Locale.ROOT, "%.1f", rating.getOverallStars())
                + " 星。依据：" + grounds;
    }

    private static String safe(Object value)
    {
        return value == null ? "" : String.valueOf(value);
    }

    private record InsertResult(ExpertServiceEvidence evidence, boolean created)
    {
    }

}
