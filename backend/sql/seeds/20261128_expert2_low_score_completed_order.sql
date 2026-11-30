-- 为 expert2（user_id=107）增加一条已完成前置环节的现场查勘工单。
-- 业务经办提交 1/2 星低分评价，credit_manager 审核通过后形成 LOW_SCORE 信用事件。
-- 工单时段位于 expert2 周二 09:00-15:15 的常规服务时间内，且已经结束，
-- 不会占用其后续接单时间。脚本可重复执行。
USE science_expert;
SET NAMES utf8mb4;

START TRANSACTION;

SET @order_id = '8a1f3c2d-7b64-4e51-9a0e-202611280001';
SET @preparation_id = '8a1f3c2d-7b64-4e51-9a0e-202611280002';
SET @invitation_id = '8a1f3c2d-7b64-4e51-9a0e-202611280003';
SET @report_version = '8a1f3c2d-7b64-4e51-9a0e-202611280004';
SET @business_rating_id = '8a1f3c2d-7b64-4e51-9a0e-202611280005';
SET @report_rating_id = '8a1f3c2d-7b64-4e51-9a0e-202611280006';
SET @quote_initial_id = '8a1f3c2d-7b64-4e51-9a0e-202611280007';
SET @quote_dispatch_id = '8a1f3c2d-7b64-4e51-9a0e-202611280008';
SET @budget_id = '8a1f3c2d-7b64-4e51-9a0e-202611280009';
SET @request_id = '8a1f3c2d-7b64-4e51-9a0e-202611280010';

SET @expert_user_id = 107;
SET @business_user_id = 108;
SET @customer_user_id = 74005;
SET @finance_user_id = 74004;
SET @report_user_id = 74007;
SET @credit_user_id = 74006;
SET @organization_id = 100;
SET @expert_id = (
    SELECT CAST(approved_id AS CHAR)
    FROM expert_approved
    WHERE user_id = @expert_user_id
    ORDER BY approved_id DESC
    LIMIT 1
);
SET @expert_member_id = 990001;
SET @business_member_id = 990002;
SET @customer_member_id = 990003;
SET @finance_member_id = 990004;
SET @report_member_id = 990005;
SET @credit_member_id = 990006;

-- 清理同一演示单的旧数据，保证脚本可重复执行。
DELETE FROM expert_profile_update_suggestion
WHERE evidence_id IN (
    SELECT evidence_id FROM expert_service_evidence
    WHERE source_event_id IN (@business_rating_id, @report_rating_id)
);
DELETE FROM expert_risk_review
WHERE source_event_id IN (@business_rating_id, @report_rating_id);
DELETE FROM expert_service_evidence
WHERE source_event_id IN (@business_rating_id, @report_rating_id);

DELETE FROM expert_service_credit_entry
WHERE rating_id IN (@business_rating_id, @report_rating_id);
DELETE FROM expert_service_evaluation
WHERE rating_id IN (@business_rating_id, @report_rating_id);
DELETE FROM expert_service_report_contribution WHERE order_id = @order_id;
DELETE FROM expert_service_report_decision WHERE order_id = @order_id;
DELETE FROM expert_service_report_version WHERE order_id = @order_id;
DELETE FROM expert_service_member_activity WHERE order_id = @order_id;
DELETE FROM expert_service_node_assignment WHERE order_id = @order_id;
DELETE FROM expert_service_node WHERE order_id = @order_id;
DELETE FROM expert_service_node_plan WHERE order_id = @order_id;
DELETE FROM expert_service_workflow_event WHERE order_id = @order_id;
DELETE FROM expert_service_timeline WHERE order_id = @order_id;
DELETE FROM expert_service_notice WHERE subject_type = 'ORDER' AND subject_id = @order_id;
DELETE FROM expert_service_assignment_confirmation WHERE order_id = @order_id;
DELETE FROM expert_service_member WHERE order_id = @order_id;
DELETE FROM expert_service_invitation WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_quote WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_budget WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_staff_log WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_revision WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_demand_location WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_demand_version WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_submit WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_order WHERE order_id = @order_id;
DELETE FROM expert_service_preparation WHERE preparation_id = @preparation_id;

-- 需求、受理、预算与办理人员。
INSERT INTO expert_service_preparation
    (preparation_id, organization_id, source_system, source_ref, audit_fact,
     customer_id, business_operator_id, status, budget_round, applicant_id,
     approved_budget, arrangement, order_id, created_at)
VALUES
    (@preparation_id, @organization_id, 'SERVICE_PORTAL', 'XQ0002',
     'expert2低分评价联调工单',
     @customer_user_id, @business_user_id, 'CREATED', 1, @customer_user_id,
     1200.00,
     JSON_OBJECT(
         'plannedStart', '2026-11-24 09:30:00',
         'plannedEnd', '2026-11-24 11:30:00',
         'experts', JSON_ARRAY(JSON_OBJECT(
             'userId', @expert_user_id,
             'responsibility', 'LEAD_EXPERT',
             'workDays', 1,
             'billingUnit', 'DAY'
         )),
         'nodes', JSON_ARRAY(),
         'serviceType', 'SURVEY',
         'region', 'LOCAL',
         'serviceScope', '工业设备现场风险查勘',
         'serviceLocation', '江西省南昌市青山湖区南京东路235号'
     ),
     @order_id, '2026-11-20 09:00:00');

INSERT INTO expert_service_demand_version
    (preparation_id, version, demand, submitted_by, submitted_at,
     decision, note, reviewer_id, reviewed_at)
VALUES
    (@preparation_id, 1,
     JSON_OBJECT(
         'serviceType', 'SURVEY',
         'serviceScope', '工业设备现场风险查勘',
         'serviceLocation', '江西省南昌市青山湖区南京东路235号',
         'region', 'LOCAL',
         'expectedStart', '2026-11-24 00:00:00',
         'expectedEnd', '2026-11-25 00:00:00',
         'expertCount', 1,
         'personDays', 1,
         'requestedBudget', 1200,
         'deliverables', '经复核通过的现场查勘报告',
         'locations', JSON_ARRAY(JSON_OBJECT(
             'level', 'ADDRESS',
             'areaPath', JSON_ARRAY('江西省', '南昌市', '青山湖区'),
             'address', '南京东路235号'
         )),
         'workloads', JSON_ARRAY(JSON_OBJECT(
             'grade', 'GENERAL',
             'people', 1,
             'quantity', 1,
             'unit', 'DAY'
         )),
         'labels', JSON_OBJECT(
             'serviceType', '现场查勘',
             'region', '本地',
             'GENERAL', '一般专业人员',
             'DAY', '天'
         )
     ),
     @customer_user_id, '2026-11-20 09:00:00',
     'APPROVE', '需求及现场地址已核对', @business_user_id, '2026-11-20 10:00:00');

INSERT INTO expert_service_demand_location
    (preparation_id, version, line_no, level_code, area_path, address)
VALUES
    (@preparation_id, 1, 1, 'ADDRESS',
     JSON_ARRAY('江西省', '南昌市', '青山湖区'), '南京东路235号');

INSERT INTO expert_service_budget
    (budget_id, preparation_id, budget_round, kind, requested, applicant,
     source_role, reason, status, approved, reviewer, review_note,
     create_time, review_time)
VALUES
    (@budget_id, @preparation_id, 1, 'INITIAL', 1200.00, @customer_user_id,
     'CUSTOMER', '按现场查勘正高级专家一天测算', 'APPROVED', 1200.00,
     @finance_user_id, '预算依据及服务范围核对通过',
     '2026-11-20 10:15:00', '2026-11-20 11:00:00');

INSERT INTO expert_service_preparation_staff_log
    (preparation_id, version, changed_by, changed_at, reason,
     first_finance_id, second_finance_id, report_id, credit_id)
VALUES
    (@preparation_id, 1, @business_user_id, '2026-11-20 11:10:00',
     '指定本单办理人员', @finance_user_id, NULL, @report_user_id, @credit_user_id);

INSERT INTO expert_service_preparation_quote
    (quote_id, preparation_id, budget_round, stage, standard_version,
     service_type, region, person_days, expert_count, expert_days, items, total, created_at)
VALUES
    (@quote_initial_id, @preparation_id, 1, 'INITIAL', 'DEMO-CNY-V2',
     'SURVEY', 'LOCAL', 1, 1, '{}',
     JSON_ARRAY(JSON_OBJECT(
         'amount', 800.00,
         'basis', 'GENERAL · 800.00 元/天 × 1',
         'code', 'SERVICE',
         'grade', 'GENERAL',
         'quantity', 1,
         'rateVersion', 'DEMO-CNY-V2',
         'unit', 'DAY',
         'unitRate', 800.00
     )), 800.00, '2026-11-20 10:15:00'),
    (@quote_dispatch_id, @preparation_id, 1, 'DISPATCH', 'DEMO-CNY-V2',
     'SURVEY', 'LOCAL', 1, 1, '{"107":1}',
     JSON_ARRAY(JSON_OBJECT(
         'amount', 1200.00,
         'basis', 'SENIOR · 1200.00 元/天 × 1',
         'code', 'SERVICE',
         'expertId', 107,
         'grade', 'SENIOR',
         'quantity', 1,
         'rateVersion', 'DEMO-CNY-V2',
         'unit', 'DAY',
         'unitRate', 1200.00
     )), 1200.00, '2026-11-21 09:00:00');

INSERT INTO expert_service_invitation
    (invitation_id, preparation_id, user_id, expert_id, responsibility,
     invitation_version, snapshot, invited_by, invited_at, reply_status,
     replied_at, reply_note)
VALUES
    (@invitation_id, @preparation_id, @expert_user_id, @expert_id, 'LEAD_EXPERT',
     1,
     JSON_OBJECT(
         'serviceType', 'SURVEY',
         'serviceScope', '工业设备现场风险查勘',
         'serviceLocation', '江西省南昌市青山湖区南京东路235号',
         'plannedStart', '2026-11-24 09:30:00',
         'plannedEnd', '2026-11-24 11:30:00',
         'responsibility', 'LEAD_EXPERT',
         'region', 'LOCAL',
         'workDays', 1,
         'billingUnit', 'DAY'
     ),
     @business_user_id, '2026-11-21 09:10:00', 'ACCEPTED',
     '2026-11-21 14:00:00', '已核对需求与现场时间');

INSERT INTO expert_service_preparation_submit
    (organization_id, user_id, request_id, preparation_id, payload)
VALUES
    (@organization_id, @customer_user_id, @request_id, @preparation_id,
     JSON_OBJECT(
         'requestId', @request_id,
         'previewRef', 'XQ0002',
         'businessOperatorId', @business_user_id,
         'demand', JSON_OBJECT(
             'serviceType', 'SURVEY',
             'serviceScope', '工业设备现场风险查勘',
             'serviceLocation', '江西省南昌市青山湖区南京东路235号',
             'region', 'LOCAL',
             'expectedStart', '2026-11-24 00:00:00',
             'expectedEnd', '2026-11-25 00:00:00',
             'expertCount', 1,
             'personDays', 1,
             'requestedBudget', 1200
         )
     ));

INSERT INTO expert_service_preparation_number (organization_id, last_number)
VALUES (@organization_id, 2)
ON DUPLICATE KEY UPDATE last_number = GREATEST(last_number, VALUES(last_number));

-- 工单及全部办理人员。
INSERT INTO expert_service_order
    (order_id, work_order_no, source_event_id, event_fingerprint,
     task_id, dispatch_id, schedule_id, division_version,
     organization_id, service_type, service_scope, service_location,
     planned_start, planned_end, approved_budget,
     execution_status, report_status, expense_status, evaluation_status,
     version, create_by, create_time, update_time)
VALUES
    (@order_id, 'SERVICE-EX2-LOW-20261124', 'DEMO-EX2-LOW-20261124',
     'expert2-low-score-completed-order-20261124',
     'TASK-EX2-LOW-20261124', 'DISPATCH-EX2-LOW-20261124',
     'SCHEDULE-EX2-LOW-20261124', '1',
     @organization_id, 'SURVEY', '工业设备现场风险查勘',
     '江西省南昌市青山湖区南京东路235号',
     '2026-11-24 09:30:00', '2026-11-24 11:30:00', 1200.00,
     'COMPLETED', 'APPROVED', 'NOT_APPLIED', 'REVIEWED',
     6, 'staff', '2026-11-21 14:05:00', '2026-11-25 10:35:00');

INSERT INTO expert_service_member
    (member_id, order_id, user_id, expert_id, responsibility,
     member_status, division_version, joined_time, confirmed_time)
VALUES
    (@expert_member_id, @order_id, @expert_user_id, @expert_id, 'LEAD_EXPERT',
     'ACTIVE', '1', '2026-11-21 14:05:00', '2026-11-24 09:15:00'),
    (@business_member_id, @order_id, @business_user_id, NULL, 'BUSINESS',
     'ACTIVE', '1', '2026-11-21 14:05:00', '2026-11-21 14:05:00'),
    (@customer_member_id, @order_id, @customer_user_id, NULL, 'CUSTOMER',
     'ACTIVE', '1', '2026-11-21 14:05:00', '2026-11-21 14:05:00'),
    (@finance_member_id, @order_id, @finance_user_id, NULL, 'FINANCE_REVIEWER',
     'ACTIVE', '1', '2026-11-21 14:05:00', '2026-11-21 14:05:00'),
    (@report_member_id, @order_id, @report_user_id, NULL, 'REPORT_REVIEWER',
     'ACTIVE', '1', '2026-11-21 14:05:00', '2026-11-21 14:05:00'),
    (@credit_member_id, @order_id, @credit_user_id, NULL, 'CREDIT_MANAGER',
     'ACTIVE', '1', '2026-11-21 14:05:00', '2026-11-21 14:05:00');

INSERT INTO expert_service_assignment_confirmation
    (invitation_id, order_id, user_id, demand_version, demand_content,
     confirmed_at, authority_receipt)
VALUES
    (@invitation_id, @order_id, @expert_user_id, '1',
     '工业设备现场风险查勘；2026-11-24 09:30-11:30；江西省南昌市青山湖区南京东路235号',
     '2026-11-21 14:00:00', '{"invitation":"accepted","source":"local"}');

-- 执行计划、节点和完成记录。
INSERT INTO expert_service_node_plan
    (order_id, template_version, plan_status, selected_nodes,
     confirmed_by, confirmed_at, division_version)
VALUES
    (@order_id, 'EXECUTION-1', 'CONFIRMED',
     JSON_ARRAY(
         JSON_OBJECT(
             'nodeCode', 'MATERIAL_REVIEW',
             'nodeName', '资料核对',
             'participantUserIds', JSON_ARRAY(),
             'plannedEnd', '2026-11-24 10:00:00',
             'responsibleUserId', 107
         ),
         JSON_OBJECT(
             'nodeCode', 'SITE_CHECK',
             'nodeName', '现场核查',
             'participantUserIds', JSON_ARRAY(),
             'plannedEnd', '2026-11-24 11:00:00',
             'responsibleUserId', 107
         ),
         JSON_OBJECT(
             'nodeCode', 'ANALYSIS_RESULT',
             'nodeName', '专业分析与成果提交',
             'participantUserIds', JSON_ARRAY(),
             'plannedEnd', '2026-11-24 11:30:00',
             'responsibleUserId', 107
         )
     ),
     @expert_user_id, '2026-11-24 09:00:00', '1');

INSERT INTO expert_service_node
    (order_id, node_code, node_name, responsible_user_id, planned_end,
     progress_percent, node_status, latest_summary, version, activity_time)
VALUES
    (@order_id, 'MATERIAL_REVIEW', '资料核对', @expert_user_id,
     '2026-11-24 10:00:00', 100, 'COMPLETED',
     '已核对设备台账、运行记录和本次查勘范围。', 2, '2026-11-24 09:55:00'),
    (@order_id, 'SITE_CHECK', '现场核查', @expert_user_id,
     '2026-11-24 11:00:00', 100, 'COMPLETED',
     '已到现场核查两处配电设备，并记录温升与绝缘检测数据。', 2, '2026-11-24 10:55:00'),
    (@order_id, 'ANALYSIS_RESULT', '专业分析与成果提交', @expert_user_id,
     '2026-11-24 11:30:00', 100, 'COMPLETED',
     '已形成风险分析意见并提交报告初稿。', 2, '2026-11-24 11:25:00');

INSERT INTO expert_service_node_assignment
    (order_id, node_code, member_id, duty, started_at, ended_at)
VALUES
    (@order_id, 'MATERIAL_REVIEW', @expert_member_id, 'OWNER',
     '2026-11-24 09:15:00', '2026-11-24 09:55:00'),
    (@order_id, 'SITE_CHECK', @expert_member_id, 'OWNER',
     '2026-11-24 09:55:00', '2026-11-24 10:55:00'),
    (@order_id, 'ANALYSIS_RESULT', @expert_member_id, 'OWNER',
     '2026-11-24 10:55:00', '2026-11-24 11:25:00');

INSERT INTO expert_service_member_activity
    (order_id, node_code, member_id, activity_time)
VALUES
    (@order_id, 'MATERIAL_REVIEW', @expert_member_id, '2026-11-24 09:55:00'),
    (@order_id, 'SITE_CHECK', @expert_member_id, '2026-11-24 10:55:00'),
    (@order_id, 'ANALYSIS_RESULT', @expert_member_id, '2026-11-24 11:25:00');

-- 正式报告、报告复核及需求方结果确认。
INSERT INTO expert_service_report_version
    (version_key, order_id, report_id, version_label, version_kind,
     authority, file_id, artifact_ref, author_member_id)
VALUES
    (@report_version, @order_id, @report_version, '1', 'FINAL',
     'LOCAL', NULL, 'demo://expert2/low-score/20261124/report-final-v1',
     @expert_member_id);

INSERT INTO expert_service_report_contribution
    (order_id, version_key, contribution_kind, expert_id, member_id)
VALUES
    (@order_id, @report_version, 'AUTHOR', @expert_id, @expert_member_id);

INSERT INTO expert_service_report_decision
    (order_id, event_id, decision_type, report_id, report_version, decision,
     event_source, source_name, occurred_at, operator_id, reason, received_time)
VALUES
    (@order_id, 'DEMO-EX2-LOW-REPORT-SUBMIT-20261124', 'REPORT',
     @report_version, @report_version, 'SUBMITTED', 'LOCAL', '专家送审',
     '2026-11-24 13:00:00', @expert_user_id, '提交现场查勘正式报告',
     '2026-11-24 13:00:00'),
    (@order_id, 'DEMO-EX2-LOW-REPORT-APPROVE-20261124', 'REPORT',
     @report_version, @report_version, 'APPROVED', 'LOCAL', '报告复核',
     '2026-11-24 15:30:00', @report_user_id, '报告依据完整，复核通过',
     '2026-11-24 15:30:00'),
    (@order_id, 'DEMO-EX2-LOW-RESULT-CONFIRM-20261125', 'RESULT',
     @report_version, @report_version, 'CONFIRMED', 'LOCAL', '需求方结果确认',
     '2026-11-25 11:00:00', @customer_user_id, '已收到最终报告并确认结果',
     '2026-11-25 11:00:00');

-- 经办低分评价，由 credit_manager 审核通过。
INSERT INTO expert_service_evaluation
    (rating_id, order_id, member_id, expert_id, target_user, evaluator,
     duty, first_score, second_score, first_dimension, second_dimension,
     first_dimension_code, second_dimension_code, grounds,
     rule_version, neutral_score, low_threshold, rating_status, created_time)
VALUES
    (@business_rating_id, @order_id, @expert_member_id, @expert_id,
     @expert_user_id, @business_user_id, 'BUSINESS', 1, 2,
     '规范与保密合规', '按约交付',
     'SERVICE_COMPLIANCE', 'PERF_COMPLETION_CREDIT',
     '[EX2-LOW-20261124] 现场查勘记录缺少关键配电柜编号；报告初稿未按约定的 11 月 24 日 13:00 前提交，补充编号后才形成可复核版本。',
     'BASE-CREDIT-V1', 3, 2, 'APPROVED', '2026-11-25 09:30:00'),
    (@report_rating_id, @order_id, @expert_member_id, @expert_id,
     @expert_user_id, @report_user_id, 'REPORT_REVIEWER', 3, 3,
     '报告质量', '证据分析',
     'PERF_REPORT_QUALITY', 'TECH_EVIDENCE_COLLECTION',
     '[EX2-LOW-20261124] 报告主体结论清晰，但配电柜编号和检测日期在补正后才补齐，整体达到可用标准。',
     'BASE-CREDIT-V1', 3, 2, 'APPROVED', '2026-11-25 10:20:00');

INSERT INTO expert_service_credit_entry
    (rating_id, kind, grounds, delta, warning, actor, created_time)
VALUES
    (@business_rating_id, 'REVIEW_APPROVED',
     '经办评价 1/2 星审核通过，综合 1.5 星，触发低分预警',
     -1, 'LOW_SCORE', @credit_user_id, '2026-11-25 10:05:00'),
    (@report_rating_id, 'REVIEW_APPROVED',
     '报告复核评价 3/3 星审核通过，未触发低分预警',
     0, NULL, @credit_user_id, '2026-11-25 10:35:00');

-- 页面时间线和审计流水。
INSERT INTO expert_service_timeline
    (order_id, stage_code, event_type, event_summary,
     operator_user_id, operator_name, event_time)
VALUES
    (@order_id, 'INTAKE', 'ASSIGNMENT_RECEIVED', '已接收生效安排并建立服务工单',
     @business_user_id, 'staff', '2026-11-21 14:05:00'),
    (@order_id, 'EXECUTION', 'PLAN_CONFIRMED', '专家确认节点计划 EXECUTION-1',
     @expert_user_id, 'expert2', '2026-11-24 09:00:00'),
    (@order_id, 'EXECUTION', 'EXPERT_CONFIRMED', '专家已确认任务并启动服务',
     @expert_user_id, 'expert2', '2026-11-24 09:15:00'),
    (@order_id, 'EXECUTION', 'NODE_PROGRESS_UPDATED', '【节点：资料核对】0% → 100%；设备台账和运行资料齐全',
     @expert_user_id, 'expert2', '2026-11-24 09:55:00'),
    (@order_id, 'EXECUTION', 'NODE_PROGRESS_UPDATED', '【节点：现场核查】0% → 100%；完成两处配电设备现场检测',
     @expert_user_id, 'expert2', '2026-11-24 10:55:00'),
    (@order_id, 'EXECUTION', 'NODE_PROGRESS_UPDATED', '【节点：专业分析与成果提交】0% → 100%；形成风险分析意见',
     @expert_user_id, 'expert2', '2026-11-24 11:25:00'),
    (@order_id, 'REPORT', 'SUBMITTED', '已提交现场查勘正式报告',
     @expert_user_id, 'expert2', '2026-11-24 13:00:00'),
    (@order_id, 'REPORT', 'APPROVED', '报告复核通过',
     @report_user_id, 'report_reviewer', '2026-11-24 15:30:00'),
    (@order_id, 'FEEDBACK', 'RATED', '业务经办提交低分评价：规范与保密合规 1 星，按约交付 2 星',
     @business_user_id, 'staff', '2026-11-25 09:30:00'),
    (@order_id, 'FEEDBACK', 'REVIEW_APPROVED', '信用管理员审核通过低分评价，信用 -1，触发 LOW_SCORE 预警',
     @credit_user_id, 'credit_manager', '2026-11-25 10:05:00'),
    (@order_id, 'FEEDBACK', 'RATED', '报告复核人提交 3/3 星评价',
     @report_user_id, 'report_reviewer', '2026-11-25 10:20:00'),
    (@order_id, 'FEEDBACK', 'REVIEW_APPROVED', '信用管理员审核通过报告复核评价，信用变化 0',
     @credit_user_id, 'credit_manager', '2026-11-25 10:35:00'),
    (@order_id, 'RESULT', 'RESULT_CONFIRMED', '需求方确认服务结果',
     @customer_user_id, 'customer', '2026-11-25 11:00:00');

INSERT INTO expert_service_workflow_event
    (order_id, stage_code, event_type, note, operator_id, operator_name, event_time)
VALUES
    (@order_id, 'INTAKE', 'ASSIGNMENT_RECEIVED', '已接收生效安排并建立服务工单',
     @business_user_id, 'staff', '2026-11-21 14:05:00'),
    (@order_id, 'EXECUTION', 'ORDER_COMPLETED', '三个执行节点全部完成，工单执行完成',
     @expert_user_id, 'expert2', '2026-11-24 11:25:00'),
    (@order_id, 'REPORT', 'REPORT_APPROVED', '正式报告复核通过',
     @report_user_id, 'report_reviewer', '2026-11-24 15:30:00'),
    (@order_id, 'FEEDBACK', 'LOW_SCORE_APPROVED', '经办 1/2 星评价审核通过，信用 -1',
     @credit_user_id, 'credit_manager', '2026-11-25 10:05:00'),
    (@order_id, 'RESULT', 'RESULT_CONFIRMED', '需求方确认服务结果',
     @customer_user_id, 'customer', '2026-11-25 11:00:00');

COMMIT;

SELECT o.order_id, o.work_order_no, o.planned_start, o.planned_end,
       o.execution_status, o.report_status, o.expense_status, o.evaluation_status,
       e.duty, e.first_score, e.second_score, e.rating_status,
       ce.delta AS credit_delta, ce.warning, ce.actor AS reviewed_by
FROM expert_service_order o
JOIN expert_service_evaluation e ON e.order_id = o.order_id
JOIN expert_service_credit_entry ce ON ce.rating_id = e.rating_id
WHERE o.order_id = @order_id
ORDER BY e.created_time;
