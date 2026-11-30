-- 跨天日期派单验证数据（MySQL 8+，可重复执行）。
-- 插入一条预算已批准、可直接进入派单安排的服务需求。
USE science_expert;
SET NAMES utf8mb4;

START TRANSACTION;

SET @preparation_id = '7d1a9a20-0000-4000-8000-000000000011';
SET @budget_id = '7d1a9a20-0000-4000-8000-000000000012';
SET @quote_id = '7d1a9a20-0000-4000-8000-000000000013';
SET @organization_id = 100;
SET @customer_id = 74005;
SET @business_id = 108;
SET @finance_id = 74004;
SET @report_id = 74007;
SET @credit_id = 74006;
SET @verification_marker = 'cross-day-arrangement-20261129';

DELETE FROM expert_service_preparation_quote
WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_staff_log
WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_budget
WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_demand_location
WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_demand_version
WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_notice
WHERE subject_type = 'PREPARATION' AND subject_id = @preparation_id;
DELETE FROM expert_service_preparation
WHERE preparation_id = @preparation_id;
DELETE FROM expert_schedule
WHERE create_by = @verification_marker;

INSERT INTO expert_service_preparation
    (preparation_id, organization_id, source_system, source_ref, audit_fact,
     customer_id, business_operator_id, status, budget_round, applicant_id,
     approved_budget, arrangement, order_id, created_at)
VALUES
    (@preparation_id, @organization_id, 'SERVICE_PORTAL', 'XQ9002',
     '跨天日期派单验证：需求已受理，预算已批准',
     @customer_id, @business_id, 'APPROVED', 1, @customer_id,
     1600.00, NULL, NULL, NOW());

INSERT INTO expert_service_demand_version
    (preparation_id, version, demand, submitted_by, submitted_at, decision,
     note, reviewer_id, reviewed_at)
VALUES
    (@preparation_id, 1,
     JSON_OBJECT(
         'serviceType', 'SURVEY',
         'serviceScope', '跨天现场查勘，计划周一至周二连续两个工作日',
         'serviceLocation', '江西省南昌市青山湖区南京东路235号',
         'region', 'LOCAL',
         'expectedStart', '2026-11-30 09:00:00',
         'expectedEnd', '2026-12-01 17:00:00',
         'expertCount', 1,
         'personDays', 2,
         'deliverables', '经复核通过的跨天现场查勘报告',
         'requestedBudget', 1600,
         'locations', JSON_ARRAY(JSON_OBJECT(
             'level', 'ADDRESS',
             'areaPath', JSON_ARRAY('江西省', '南昌市', '青山湖区'),
             'address', '南京东路235号'
         )),
         'workloads', JSON_ARRAY(JSON_OBJECT(
             'grade', 'GENERAL',
             'people', 1,
             'quantity', 2,
             'unit', 'DAY'
         )),
         'labels', JSON_OBJECT(
             'serviceType', '现场查勘',
             'region', '本地',
             'GENERAL', '一般专业人员',
             'DAY', '天'
         )
     ),
     @customer_id, '2026-11-29 10:00:00', 'APPROVE',
     '需求已受理，用于验证跨天日期派单', @business_id, '2026-11-29 10:10:00');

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
    (@budget_id, @preparation_id, 1, 'INITIAL', 1600.00, @customer_id,
     'CUSTOMER', '跨天现场查勘两天预算', 'APPROVED', 1600.00, @finance_id,
     '预算审批通过', NOW(), NOW());

INSERT INTO expert_service_preparation_staff_log
    (preparation_id, version, changed_by, changed_at, reason,
     first_finance_id, second_finance_id, report_id, credit_id)
VALUES
    (@preparation_id, 1, @business_id, NOW(), '跨天派单验证人员指派',
     @finance_id, NULL, @report_id, @credit_id);

INSERT INTO expert_service_preparation_quote
    (quote_id, preparation_id, budget_round, stage, standard_version,
     service_type, region, person_days, expert_count, expert_days,
     items, total, created_at)
VALUES
    (@quote_id, @preparation_id, 1, 'INITIAL', 'DEMO-CNY-V2',
     'SURVEY', 'LOCAL', 2, 1, '{}',
     JSON_ARRAY(JSON_OBJECT(
         'amount', 1600.00,
         'basis', 'GENERAL · 800.00 元/天 × 2',
         'code', 'SERVICE',
         'grade', 'GENERAL',
         'quantity', 2,
         'rateVersion', 'DEMO-CNY-V2',
         'unit', 'DAY',
         'unitRate', 800.00
     )), 1600.00, NOW());

-- 专家 106 在周一、周二均有 09:00-17:00 服务时段，用于验证跨夜不要求连续工作。
INSERT INTO expert_schedule
    (user_id, weekday, start_time, end_time, service_mode, effective_from,
     create_by, create_time, update_by, update_time)
VALUES
    (106, 1, '09:00', '17:00', 'REMOTE', '2026-11-01',
     @verification_marker, NOW(), @verification_marker, NOW()),
    (106, 2, '09:00', '17:00', 'REMOTE', '2026-11-01',
     @verification_marker, NOW(), @verification_marker, NOW());

COMMIT;

SELECT preparation_id, source_ref, status, approved_budget,
       '2026-11-30' AS work_start_date, '2026-12-01' AS work_end_date
FROM expert_service_preparation
WHERE preparation_id = @preparation_id;
