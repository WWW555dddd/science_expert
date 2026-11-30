-- 清除业务工单全流程演示数据，并移除仅为演示授予的服务角色。
-- 保留模板、费用标准、评价规则等系统配置。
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

DELETE FROM sys_user_role
WHERE (user_id = 1 AND role_id IN (74105, 74108))
   OR (user_id = 101 AND role_id IN (74104, 74106, 74107));

COMMIT;
