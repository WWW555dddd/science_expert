package com.ruoyi.expert.domain;

import java.time.LocalDateTime;
import java.util.List;

/** 评价的维度、规则快照与不可覆盖的审核记录。 */
public final class ServiceFeedback {
    private ServiceFeedback() {
    }

    private static double overallStars(String dimensionCode, int first, int second) {
        return dimensionCode == null ? Math.round((first + second) / 2.0) : (first + second) / 2.0;
    }

    public record Decision(String decision, String grounds) {
    }

    public record Note(String grounds) {
    }

    public record Rating(String expertId, String duty, Integer firstScore, Integer secondScore, String grounds, Long memberId) {
    }

    public record Rule(String version, int neutralScore, int lowThreshold) {
    }

    public record Dimensions(String duty, String first, String second, String firstCode, String secondCode,
            String hint, String example) {
    }

    public record ResultDecision(Long decisionId, String decision, String grounds, Long actor,
            LocalDateTime createdTime) {
    }

    public record RatingRow(String id, String expertId, Long targetUser, Long evaluator, String duty,
            int firstScore, int secondScore, String firstDimension, String secondDimension, String grounds,
            String ruleVersion, Integer neutralScore, Integer lowThreshold, String status,
            LocalDateTime createdTime, Long memberId, String firstDimensionCode, String secondDimensionCode) {
        public double getOverallStars() {
            return overallStars(firstDimensionCode, firstScore, secondScore);
        }

        public int roundedScore() {
            return (firstScore + secondScore + 1) / 2;
        }

        /** 旧表单保留原来的整数闭区间，新画像表单按实际均分的开区间预警。 */
        public boolean triggersWarning() {
            return firstDimensionCode == null ? roundedScore() <= lowThreshold : getOverallStars() < lowThreshold;
        }
    }

    public record ProfileRating(String ratingId, String orderId, Long memberId, String duty, String ruleVersion,
            String firstDimensionCode, String firstDimension, int firstScore,
            String secondDimensionCode, String secondDimension, int secondScore,
            String grounds, int creditDelta, boolean lowScoreWarning, LocalDateTime reviewedAt) {
        public double getOverallStars() {
            return overallStars(firstDimensionCode, firstScore, secondScore);
        }
    }

    public record OrderFeedback(String orderId, int creditDelta, int warnings, List<ProfileRating> ratings) {
    }

    public record ProfileFeedback(long userId, List<OrderFeedback> orders) {
    }

    public record CreditEvent(String ratingId, String kind, String note, int delta, String warning,
            Long actor, LocalDateTime createdTime) {
    }

    public record CreditTotal(String expertId, int delta, int reviewedRatings, int warnings) {
    }

    public record Applicability(Long memberId, String expertId, String reason) {
    }

    public record Timing(String expertId, LocalDateTime joinedAt, LocalDateTime startedAt, Long startMinutes,
            long overdueNodes) {
    }

    public record CustomerTarget(String expertId, String name, Long memberId) {
    }

    public record Overview(List<ResultDecision> decisions, List<RatingRow> ratings, List<CreditEvent> history,
            List<CreditTotal> credits, List<Dimensions> forms, Rule rule,
            List<Applicability> noService, List<String> contributors, List<Timing> timings,
            List<CustomerTarget> customerTargets, boolean ratingEnabled, boolean resultReadOnly, List<Long> contributorMembers) {
    }
}
