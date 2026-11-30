-- 将来源工单评价已被申诉撤销、但仍处于待处理的低分风险自动关闭（MySQL 8+，可重复执行）。
USE science_expert;

ALTER TABLE expert_risk_review
    MODIFY COLUMN status VARCHAR(16) NOT NULL DEFAULT 'OPEN'
    COMMENT 'OPEN/ACKNOWLEDGED/DISMISSED/CANCELLED';

UPDATE expert_risk_review r
JOIN expert_service_evaluation e
  ON e.rating_id = r.source_event_id
LEFT JOIN expert_service_credit_entry a
  ON a.rating_id = e.rating_id
 AND a.kind = 'APPEAL_OVERTURNED'
LEFT JOIN sys_user u
  ON u.user_id = a.actor
SET r.status = 'CANCELLED',
    r.reviewer_id = COALESCE(r.reviewer_id, a.actor),
    r.reviewer_name = COALESCE(NULLIF(r.reviewer_name, ''), u.user_name),
    r.review_comment = CONCAT(
        '来源工单评价申诉成立，评价已撤销',
        CASE
            WHEN a.grounds IS NULL OR a.grounds = '' THEN ''
            ELSE CONCAT('；申诉处理依据：', a.grounds)
        END
    ),
    r.version = r.version + 1,
    r.resolved_time = COALESCE(r.resolved_time, a.created_time, NOW()),
    r.update_time = NOW()
WHERE r.status = 'OPEN'
  AND r.risk_type = 'LOW_EVALUATION'
  AND r.source_system = 'service-feedback'
  AND e.rating_status = 'OVERTURNED';
