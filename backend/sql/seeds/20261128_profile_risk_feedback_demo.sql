-- 画像评价与低分风险联调数据（MySQL 8+，可重复执行）。
-- 为专家106插入两条已审核评价：
--   1. 经办人4/5星正向评价，产生+2积分，不触发低分预警；
--   2. 需求方1/2星负向评价，产生-1积分，并触发低分预警。
USE science_expert;

START TRANSACTION;

SET @demo_expert_user_id = 106;
SET @demo_expert_id = (
    SELECT CAST(approved_id AS CHAR)
    FROM expert_approved
    WHERE user_id = @demo_expert_user_id
    LIMIT 1
);
SET @demo_org = (
    SELECT dept_id FROM sys_user
    WHERE user_id = @demo_expert_user_id
    LIMIT 1
);

DELETE FROM expert_profile_update_suggestion
WHERE evidence_id IN (
    SELECT evidence_id FROM expert_service_evidence
    WHERE source_event_id IN (
        'a1111111-1111-4111-8111-111111111111',
        'b2222222-2222-4222-8222-222222222222'
    )
);

DELETE FROM expert_risk_review
WHERE source_event_id IN (
    'a1111111-1111-4111-8111-111111111111',
    'b2222222-2222-4222-8222-222222222222'
);

DELETE FROM expert_service_evidence
WHERE source_event_id IN (
    'a1111111-1111-4111-8111-111111111111',
    'b2222222-2222-4222-8222-222222222222'
);

DELETE FROM expert_service_credit_entry
WHERE rating_id IN (
    'a1111111-1111-4111-8111-111111111111',
    'b2222222-2222-4222-8222-222222222222'
);

DELETE FROM expert_service_evaluation
WHERE rating_id IN (
    'a1111111-1111-4111-8111-111111111111',
    'b2222222-2222-4222-8222-222222222222'
);

DELETE FROM expert_service_member
WHERE member_id IN (980001, 980002, 980003, 980004);

DELETE FROM expert_service_order
WHERE order_id IN (
    'a1111111-0000-4000-8000-000000000001',
    'b2222222-0000-4000-8000-000000000002'
);

INSERT INTO expert_service_order
    (order_id, work_order_no, source_event_id, event_fingerprint,
     task_id, dispatch_id, schedule_id, division_version,
     organization_id, service_type, service_scope, service_location,
     planned_start, planned_end, approved_budget,
     execution_status, report_status, expense_status, evaluation_status,
     version, create_by, create_time, update_time)
VALUES
    ('a1111111-0000-4000-8000-000000000001',
     'DEMO-WO-20261128-A', 'DEMO-SOURCE-20261128-A',
     'demo-fingerprint-20261128-a', 'DEMO-TASK-20261128-A',
     'DEMO-DISPATCH-20261128-A', 'DEMO-SCHEDULE-20261128-A', '1',
     @demo_org, 'TECH_INSURANCE_REVIEW', '正向服务评价与画像更新演示',
     '江西省南昌市', NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 9 DAY, 1000.00,
     'IN_PROGRESS', 'APPROVED', 'NOT_APPLICABLE', 'REVIEWED',
     1, 'seed', NOW(), NOW()),
    ('b2222222-0000-4000-8000-000000000002',
     'DEMO-WO-20261128-B', 'DEMO-SOURCE-20261128-B',
     'demo-fingerprint-20261128-b', 'DEMO-TASK-20261128-B',
     'DEMO-DISPATCH-20261128-B', 'DEMO-SCHEDULE-20261128-B', '1',
     @demo_org, 'TECH_INSURANCE_REVIEW', '低分服务评价与风险预警演示',
     '江西省南昌市', NOW() - INTERVAL 5 DAY, NOW() - INTERVAL 4 DAY, 1000.00,
     'IN_PROGRESS', 'APPROVED', 'NOT_APPLICABLE', 'REVIEWED',
     1, 'seed', NOW(), NOW());

INSERT INTO expert_service_member
    (member_id, order_id, user_id, expert_id, responsibility,
     member_status, division_version, joined_time, confirmed_time)
VALUES
    (980001, 'a1111111-0000-4000-8000-000000000001',
     108, @demo_expert_id, 'BUSINESS', 'ACTIVE', '1',
     NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 10 DAY),
    (980002, 'b2222222-0000-4000-8000-000000000002',
     1, @demo_expert_id, 'CUSTOMER', 'ACTIVE', '1',
     NOW() - INTERVAL 5 DAY, NOW() - INTERVAL 5 DAY),
    (980003, 'a1111111-0000-4000-8000-000000000001',
     @demo_expert_user_id, @demo_expert_id, 'LEAD_EXPERT', 'ACTIVE', '1',
     NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 10 DAY),
    (980004, 'b2222222-0000-4000-8000-000000000002',
     @demo_expert_user_id, @demo_expert_id, 'LEAD_EXPERT', 'ACTIVE', '1',
     NOW() - INTERVAL 5 DAY, NOW() - INTERVAL 5 DAY);

INSERT INTO expert_service_node_plan
    (order_id, template_version, plan_status, selected_nodes,
     confirmed_by, confirmed_at, division_version)
VALUES
    ('a1111111-0000-4000-8000-000000000001',
     'EXECUTION-1', 'PENDING', '[]', NULL, NULL, '1'),
    ('b2222222-0000-4000-8000-000000000002',
     'EXECUTION-1', 'PENDING', '[]', NULL, NULL, '1')
ON DUPLICATE KEY UPDATE
    template_version = VALUES(template_version),
    plan_status = VALUES(plan_status),
    selected_nodes = VALUES(selected_nodes),
    confirmed_by = VALUES(confirmed_by),
    confirmed_at = VALUES(confirmed_at),
    division_version = VALUES(division_version);

INSERT INTO expert_service_evaluation
    (rating_id, order_id, member_id, expert_id, target_user, evaluator,
     duty, first_score, second_score, first_dimension, second_dimension,
     first_dimension_code, second_dimension_code, grounds,
     rule_version, neutral_score, low_threshold, rating_status, created_time)
VALUES
    ('a1111111-1111-4111-8111-111111111111',
     'a1111111-0000-4000-8000-000000000001', 980001, @demo_expert_id,
     @demo_expert_user_id, 108, 'BUSINESS', 4, 5,
     '规范与保密合规', '按约交付', 'SERVICE_COMPLIANCE',
     'PERF_COMPLETION_CREDIT',
     '交接时逐项核对材料清单，报告按约定时间提交，内容完整。',
     'BASE-CREDIT-V1', 3, 2, 'APPROVED', NOW() - INTERVAL 3 DAY),
    ('b2222222-2222-4222-8222-222222222222',
     'b2222222-0000-4000-8000-000000000002', 980002, @demo_expert_id,
     @demo_expert_user_id, 1, 'CUSTOMER', 1, 2,
     '成果可用性', '响应时效', 'PERF_REPORT_QUALITY',
     'SERVICE_RESPONSE',
     '材料交接缺少清单，约定周二提交的报告周四才收到。',
     'BASE-CREDIT-V1', 3, 2, 'APPROVED', NOW() - INTERVAL 2 DAY);

INSERT INTO expert_service_credit_entry
    (rating_id, kind, grounds, delta, warning, actor, created_time)
VALUES
    ('a1111111-1111-4111-8111-111111111111', 'REVIEW_APPROVED',
     '经办人评价审核通过，计入正向服务积分', 2, NULL, 1,
     NOW() - INTERVAL 3 DAY),
    ('b2222222-2222-4222-8222-222222222222', 'REVIEW_APPROVED',
     '需求方评价审核通过，低分预警', -1, 'LOW_SCORE', 1,
     NOW() - INTERVAL 2 DAY);

COMMIT;

SELECT rating_id, order_id, target_user, duty, first_score, second_score,
       rating_status, created_time
FROM expert_service_evaluation
WHERE target_user = @demo_expert_user_id
  AND rating_id IN (
      'a1111111-1111-4111-8111-111111111111',
      'b2222222-2222-4222-8222-222222222222'
  )
ORDER BY rating_id;
