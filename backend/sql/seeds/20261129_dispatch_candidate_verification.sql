-- 派单候选验证数据（MySQL 8+，可重复执行）。
-- 仅在独立演示库执行；验证完成后运行同名 cleanup 脚本清理。
USE science_expert;
SET NAMES utf8mb4;

START TRANSACTION;

SET @preparation_id = '7d1a9a20-0000-4000-8000-000000000001';
SET @budget_id = '7d1a9a20-0000-4000-8000-000000000002';
SET @quote_id = '7d1a9a20-0000-4000-8000-000000000003';
SET @organization_id = 100;
SET @customer_id = 74005;
SET @business_id = 108;
SET @finance_id = 74004;
SET @report_id = 74007;
SET @credit_id = 74006;
SET @verification_marker = 'dispatch-candidate-20261129';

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
WHERE user_id = 107 AND create_by = @verification_marker;

INSERT INTO expert_service_preparation
    (preparation_id, organization_id, source_system, source_ref, audit_fact,
     customer_id, business_operator_id, status, budget_round, applicant_id,
     approved_budget, arrangement, order_id, created_at)
VALUES
    (@preparation_id, @organization_id, 'SERVICE_PORTAL', 'XQ9001',
     '派单候选验证：预算已批准，可直接进入专家安排',
     @customer_id, @business_id, 'APPROVED', 1, @customer_id,
     1200.00, NULL, NULL, NOW());

INSERT INTO expert_service_demand_version
    (preparation_id, version, demand, submitted_by, submitted_at, decision,
     note, reviewer_id, reviewed_at)
VALUES
    (@preparation_id, 1,
     JSON_OBJECT(
         'serviceType', 'SURVEY',
         'serviceScope', '验证派单候选与每周上限已移除',
         'serviceLocation', '江西省南昌市青山湖区南京东路235号',
         'region', 'LOCAL',
         'expectedStart', '2026-11-30 09:00:00',
         'expectedEnd', '2026-11-30 11:00:00',
         'expertCount', 1,
         'personDays', 1,
         'deliverables', '经复核通过的现场查勘报告',
         'requestedBudget', 1200,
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
     @customer_id, '2026-11-29 09:00:00', 'APPROVE',
     '需求已受理，用于验证派单候选', @business_id, '2026-11-29 09:10:00');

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
    (@budget_id, @preparation_id, 1, 'INITIAL', 1200.00, @customer_id,
     'CUSTOMER', '派单候选验证预算', 'APPROVED', 1200.00, @finance_id,
     '验证预算审批通过', NOW(), NOW());

INSERT INTO expert_service_preparation_staff_log
    (preparation_id, version, changed_by, changed_at, reason,
     first_finance_id, second_finance_id, report_id, credit_id)
VALUES
    (@preparation_id, 1, @business_id, NOW(), '派单候选验证人员指派',
     @finance_id, NULL, @report_id, @credit_id);

INSERT INTO expert_service_preparation_quote
    (quote_id, preparation_id, budget_round, stage, standard_version,
     service_type, region, person_days, expert_count, expert_days,
     items, total, created_at)
VALUES
    (@quote_id, @preparation_id, 1, 'INITIAL', 'DEMO-CNY-V2',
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
     )), 800.00, NOW());

-- 专家 106 原有周一 07:30-16:15 已覆盖任务时段。
-- 为专家 107 临时增加周一 08:00-12:00，验证排单时只检查时间覆盖和冲突。
INSERT INTO expert_schedule
    (user_id, weekday, start_time, end_time, service_mode, effective_from,
     create_by, create_time, update_by, update_time)
VALUES
    (107, 1, '08:00', '12:00', 'REMOTE', '2026-11-01',
     @verification_marker, NOW(), @verification_marker, NOW());

COMMIT;

SELECT preparation_id, source_ref, status, approved_budget,
       '2026-11-30 09:00:00' AS service_start,
       '2026-11-30 11:00:00' AS service_end
FROM expert_service_preparation
WHERE preparation_id = @preparation_id;
