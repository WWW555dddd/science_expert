-- 清理业务工单、评价、画像评价、风险与信誉联调数据，
-- 并创建一条由专家从节点计划开始操作的最初工单（MySQL 8+，可重复执行）。
USE science_expert;

START TRANSACTION;
SET FOREIGN_KEY_CHECKS = 0;

DELETE FROM expert_service_assignment_confirmation;
DELETE FROM expert_service_budget;
DELETE FROM expert_service_change_request;
DELETE FROM expert_service_coordination;
DELETE FROM expert_service_credit_entry;
DELETE FROM expert_service_demand_location;
DELETE FROM expert_service_demand_version;
DELETE FROM expert_service_document;
DELETE FROM expert_service_evaluation;
DELETE FROM expert_service_exchange;
DELETE FROM expert_service_expense_line_review;
DELETE FROM expert_service_expense_review;
DELETE FROM expert_service_expense_line;
DELETE FROM expert_service_expense;
DELETE FROM expert_service_file_ref;
DELETE FROM expert_service_finance_receipt;
DELETE FROM expert_service_invitation;
DELETE FROM expert_service_invite_evidence;
DELETE FROM expert_service_issue_node;
DELETE FROM expert_service_issue;
DELETE FROM expert_service_material_grant;
DELETE FROM expert_service_member_activity;
DELETE FROM expert_service_member;
DELETE FROM expert_service_node_assignment;
DELETE FROM expert_service_node_handoff;
DELETE FROM expert_service_node;
DELETE FROM expert_service_node_plan;
DELETE FROM expert_service_notice;
DELETE FROM expert_service_order;
DELETE FROM expert_service_preparation_number;
DELETE FROM expert_service_preparation_quote;
DELETE FROM expert_service_preparation_revision;
DELETE FROM expert_service_preparation_staff_log;
DELETE FROM expert_service_preparation_submit;
DELETE FROM expert_service_preparation;
DELETE FROM expert_service_private_object;
DELETE FROM expert_service_report_contribution;
DELETE FROM expert_service_report_decision;
DELETE FROM expert_service_report_version;
DELETE FROM expert_service_workflow_event;

SET FOREIGN_KEY_CHECKS = 1;

DELETE FROM expert_service_evidence;
DELETE FROM expert_profile_update_suggestion;
DELETE FROM expert_risk_review;
DELETE FROM expert_credit_log;
DELETE FROM expert_release_version
WHERE trigger_type = 'SERVICE_EVIDENCE_APPROVED';
DELETE FROM expert_status_log
WHERE reason LIKE '风险预警确认后信誉分降至%';

UPDATE expert_profile p
LEFT JOIN (
    SELECT user_id, MAX(graph_version) AS graph_version
    FROM expert_release_version
    GROUP BY user_id
) r ON r.user_id = p.user_id
SET p.graph_version = COALESCE(r.graph_version, 0),
    p.credit_score = 100,
    p.service_status = CASE
        WHEN p.review_status = 'APPROVED' THEN 'AVAILABLE'
        ELSE 'PENDING_CERTIFICATION'
    END,
    p.update_time = NOW();

UPDATE expert_approved a
JOIN expert_profile p ON p.user_id = a.user_id
SET a.graph_version = p.graph_version,
    a.service_status = p.service_status,
    a.snapshot_json = JSON_SET(
        COALESCE(a.snapshot_json, JSON_OBJECT()),
        '$.graphVersion', p.graph_version,
        '$.creditScore', p.credit_score,
        '$.serviceStatus', p.service_status
    );

-- admin 作为本单需求方；checker 同时承担本单财务、报告复核和信用管理。
INSERT IGNORE INTO sys_user_role (user_id, role_id)
VALUES
    (1, 74105),
    (1, 74108),
    (101, 74104),
    (101, 74106),
    (101, 74107);

SET @demo_expert_id = (
    SELECT CAST(approved_id AS CHAR)
    FROM expert_approved
    WHERE user_id = 106
    LIMIT 1
);

INSERT INTO expert_service_order
    (order_id, work_order_no, source_event_id, event_fingerprint,
     task_id, dispatch_id, schedule_id, division_version,
     organization_id, service_type, service_scope, service_location,
     planned_start, planned_end, approved_budget,
     execution_status, report_status, expense_status, evaluation_status,
     version, create_by, create_time, update_time)
VALUES
    ('11111111-1111-4111-8111-111111111111',
     'DEMO-INITIAL-20261128-001', 'DEMO-INITIAL-SOURCE-20261128-001',
     'demo-initial-fingerprint-20261128', 'DEMO-INITIAL-TASK-20261128',
     'DEMO-INITIAL-DISPATCH-20261128', 'DEMO-INITIAL-SCHEDULE-20261128', '1',
     100, 'TECH_INSURANCE_REVIEW', '科技保险专家服务全流程演示',
     '江西省南昌市', '2026-12-05 09:00:00', '2026-12-12 18:00:00', 3000.00,
     'WAIT_CONFIRM', 'NOT_SUBMITTED', 'NOT_APPLIED', 'NOT_STARTED',
     1, 'seed', NOW(), NOW());

INSERT INTO expert_service_member
    (member_id, order_id, user_id, expert_id, responsibility,
     member_status, division_version, joined_time, confirmed_time)
VALUES
    (981001, '11111111-1111-4111-8111-111111111111',
     108, NULL, 'BUSINESS', 'ACTIVE', '1', NOW(), NOW()),
    (981002, '11111111-1111-4111-8111-111111111111',
     106, @demo_expert_id, 'LEAD_EXPERT', 'ACTIVE', '1', NOW(), NULL),
    (981003, '11111111-1111-4111-8111-111111111111',
     1, NULL, 'CUSTOMER', 'ACTIVE', '1', NOW(), NOW()),
    (981004, '11111111-1111-4111-8111-111111111111',
     101, NULL, 'FINANCE_REVIEWER', 'ACTIVE', '1', NOW(), NOW()),
    (981005, '11111111-1111-4111-8111-111111111111',
     101, NULL, 'REPORT_REVIEWER', 'ACTIVE', '1', NOW(), NOW()),
    (981006, '11111111-1111-4111-8111-111111111111',
     101, NULL, 'CREDIT_MANAGER', 'ACTIVE', '1', NOW(), NOW()),
    (981007, '11111111-1111-4111-8111-111111111111',
     1, NULL, 'FINANCE_REVIEWER', 'ACTIVE', '1', NOW(), NOW()),
    (981008, '11111111-1111-4111-8111-111111111111',
     1, NULL, 'CREDIT_MANAGER', 'ACTIVE', '1', NOW(), NOW());

INSERT INTO expert_service_assignment_confirmation
    (invitation_id, order_id, user_id, demand_version,
     demand_content, confirmed_at, authority_receipt)
VALUES
    ('981002', '11111111-1111-4111-8111-111111111111',
     106, 'DEMAND-INITIAL-20261128',
     '科技保险专家服务全流程演示', NOW(), '{"source":"mock-initial-flow"}');

INSERT INTO expert_service_node_plan
    (order_id, template_version, plan_status, selected_nodes,
     confirmed_by, confirmed_at, division_version)
VALUES
    ('11111111-1111-4111-8111-111111111111',
     'EXECUTION-1', 'PENDING', '[]', NULL, NULL, '1');

COMMIT;

SELECT order_id, work_order_no, execution_status, report_status,
       expense_status, evaluation_status
FROM expert_service_order
WHERE order_id = '11111111-1111-4111-8111-111111111111';

SELECT user_id, real_name, credit_score, service_status, graph_version
FROM expert_profile
ORDER BY user_id;
