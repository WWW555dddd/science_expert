-- 清理派单候选验证数据（MySQL 8+，可重复执行）。
USE science_expert;

START TRANSACTION;

SET @preparation_id = '7d1a9a20-0000-4000-8000-000000000001';
SET @verification_marker = 'dispatch-candidate-20261129';
SET @order_id = (
    SELECT order_id
    FROM expert_service_preparation
    WHERE preparation_id = @preparation_id
    LIMIT 1
);

DELETE FROM expert_service_notice
WHERE (subject_type = 'PREPARATION' AND subject_id = @preparation_id)
   OR (subject_type = 'ORDER' AND subject_id = @order_id)
   OR record_id IN (
       SELECT rating_id
       FROM expert_service_evaluation
       WHERE order_id = @order_id
   );

DELETE FROM expert_service_report_contribution WHERE order_id = @order_id;
DELETE FROM expert_service_report_decision WHERE order_id = @order_id;
DELETE FROM expert_service_report_version WHERE order_id = @order_id;
DELETE FROM expert_service_member_activity WHERE order_id = @order_id;
DELETE FROM expert_service_node_assignment WHERE order_id = @order_id;
DELETE FROM expert_service_node WHERE order_id = @order_id;
DELETE FROM expert_service_node_plan WHERE order_id = @order_id;
DELETE FROM expert_service_credit_entry
WHERE rating_id IN (
    SELECT rating_id FROM expert_service_evaluation WHERE order_id = @order_id
);
DELETE FROM expert_service_evaluation WHERE order_id = @order_id;
DELETE FROM expert_service_assignment_confirmation WHERE order_id = @order_id;
DELETE FROM expert_service_workflow_event WHERE order_id = @order_id;
DELETE FROM expert_service_member WHERE order_id = @order_id;
DELETE FROM expert_service_order WHERE order_id = @order_id;

DELETE FROM expert_service_invitation WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_quote WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_staff_log WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_budget WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_revision WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_demand_location WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_demand_version WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation_submit WHERE preparation_id = @preparation_id;
DELETE FROM expert_service_preparation WHERE preparation_id = @preparation_id;

DELETE FROM expert_schedule
WHERE user_id = 107 AND create_by = @verification_marker;

COMMIT;
