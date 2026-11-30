package com.ruoyi.expert.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.expert.domain.ServiceFeedback.*;

public interface ServiceFeedbackMapper
{
    String lockOrder(String orderId);
    List<Rule> rules();
    String selectRatingStatusForUpdate(@Param("id") String id);
    CreditTotal creditSummary(@Param("org") Long org, @Param("expertId") String expertId);
    List<ProfileRating> profileRatings(@Param("org") Long org, @Param("userId") long userId);
    List<Long> selectExpertIdsByOrganization(@Param("org") Long org);
    List<ResultDecision> decisions(String orderId);
    List<RatingRow> ratings(String orderId);
    List<CreditEvent> history(String orderId);
    int insertDecision(@Param("orderId") String orderId, @Param("d") Decision d, @Param("actor") Long actor);
    void insertRating(@Param("orderId") String orderId, @Param("id") String id, @Param("r") Rating r,
            @Param("form") Dimensions form, @Param("rule") Rule rule, @Param("member") Long member, @Param("target") Long target, @Param("actor") Long actor);
    void setRatingStatus(@Param("id") String id, @Param("status") String status);
    void event(@Param("id") String id, @Param("kind") String kind, @Param("grounds") String grounds,
            @Param("delta") int delta, @Param("warning") String warning, @Param("actor") Long actor);
    void updateOrder(@Param("orderId") String orderId, @Param("status") String status);
    void timeline(@Param("orderId") String orderId, @Param("kind") String kind, @Param("message") String message,
            @Param("actor") Long actor, @Param("name") String name);
}
