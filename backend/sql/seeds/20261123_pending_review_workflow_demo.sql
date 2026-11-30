-- 两类待审核业务流程演示数据（MySQL 8+，可重复执行）。
-- 1. 管理员：待审批的画像评价。
-- 2. 管理员：待处理的风险预警。
USE science_expert;

START TRANSACTION;

SET @demo_expert_user_id = coalesce(
    (
        SELECT user_id
        FROM expert_profile
        WHERE user_id = 106
          AND review_status = 'APPROVED'
          AND del_flag = '0'
        LIMIT 1
    ),
    (
        SELECT user_id
        FROM expert_profile
        WHERE review_status = 'APPROVED'
          AND service_status = 'AVAILABLE'
          AND del_flag = '0'
        ORDER BY user_id
        LIMIT 1
    )
);

-- 一、管理员待审批的画像评价。
INSERT INTO expert_service_evidence
    (source_event_id, expert_user_id, evidence_type, external_task_id,
     source_system, source_kind, occurred_at, title, summary, raw_payload,
     source_digest, processing_status, received_by, create_by, create_time)
VALUES
    ('DEMO-PROFILE-REVIEW-20261123-001', @demo_expert_user_id,
     'SERVICE_REPORT', 'DEMO-PROFILE-TASK-20261123-001',
     'demo-review-seed', 'MOCK', date_sub(now(), interval 2 hour),
     '画像评价模拟服务报告',
     '模拟服务按期完成，成果完整并得到需求方认可，建议上调报告质量与同类项目经验维度。',
     json_object('taskId', 'DEMO-PROFILE-TASK-20261123-001',
                 'result', 'GOOD'),
     'demo-profile-review-seed-001', 'SUGGESTED',
     'seed', 'seed', now())
ON DUPLICATE KEY UPDATE
    expert_user_id = values(expert_user_id),
    occurred_at = values(occurred_at),
    title = values(title),
    summary = values(summary),
    raw_payload = values(raw_payload),
    processing_status = 'SUGGESTED',
    update_time = now();

SET @demo_profile_evidence_id = (
    SELECT evidence_id
    FROM expert_service_evidence
    WHERE source_event_id = 'DEMO-PROFILE-REVIEW-20261123-001'
    LIMIT 1
);

DELETE FROM expert_profile_update_suggestion
WHERE evidence_id = @demo_profile_evidence_id;

INSERT INTO expert_profile_update_suggestion
    (evidence_id, user_id, status, summary, confidence, version,
     create_time, update_time)
VALUES
    (@demo_profile_evidence_id, @demo_expert_user_id, 'PENDING',
     '模拟服务报告呈现正向反馈，建议小幅上调历史报告质量和同类项目经验；当前记录等待管理员审批。',
     0.82, 0, now(), now());

SET @demo_suggestion_id = last_insert_id();

INSERT INTO expert_profile_update_suggestion_item
    (suggestion_id, dimension_code, dimension_name, before_score,
     suggested_score, reason, evidence, confidence, create_time)
VALUES
    (@demo_suggestion_id, 'PERF_REPORT_QUALITY', '历史报告质量', 80, 84,
     '模拟报告按期完成、结构完整且获得需求方认可，建议小幅上调。',
     '模拟画像评价服务报告：成果按期交付，报告结构完整，需求方评价良好。',
     0.84, now()),
    (@demo_suggestion_id, 'PERF_SIMILAR_PROJECT', '同类项目经验', 72, 76,
     '模拟任务形成了新的同类项目履历，建议补充画像证据。',
     '模拟画像评价服务报告：已完成相近产业方向的科技保险专家服务。',
     0.78, now());

-- 二、管理员待处理的风险预警。
INSERT INTO expert_risk_review
    (evidence_id, source_event_id, expert_user_id, risk_type, severity,
     title, summary, status, reviewer_id, reviewer_name, review_comment,
     source_system, source_kind, occurred_at, version, create_time,
     update_time, resolved_time)
VALUES
    (NULL, 'DEMO-RISK-REVIEW-20261123-001', @demo_expert_user_id,
     'LOW_EVALUATION', 'MEDIUM', '模拟低评价风险预警',
     '需求方反馈本次模拟服务响应偏慢，需要管理员核实并记录处理结论；当前预警仍待审核。',
     'OPEN', NULL, NULL, NULL, 'demo-review-seed', 'MOCK',
     date_sub(now(), interval 30 minute), 0, now(), now(), NULL)
ON DUPLICATE KEY UPDATE
    expert_user_id = values(expert_user_id),
    severity = values(severity),
    title = values(title),
    summary = values(summary),
    status = 'OPEN',
    reviewer_id = NULL,
    reviewer_name = NULL,
    review_comment = NULL,
    source_system = values(source_system),
    source_kind = values(source_kind),
    occurred_at = values(occurred_at),
    version = 0,
    update_time = now(),
    resolved_time = NULL;

COMMIT;

SELECT
    @demo_expert_user_id AS expert_user_id,
    @demo_suggestion_id AS pending_profile_suggestion_id,
    (
        SELECT risk_id
        FROM expert_risk_review
        WHERE source_event_id = 'DEMO-RISK-REVIEW-20261123-001'
        LIMIT 1
    ) AS pending_risk_review_id;
