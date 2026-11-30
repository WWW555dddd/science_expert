-- 移除旧版开放专家查询、资格核验、独立接单和正式安排入口（MySQL 8+，可重复执行）。
-- 旧版业务快照和接单确认表不再保留。
USE science_expert;

START TRANSACTION;

DELETE FROM sys_role_menu
WHERE menu_id IN (3060, 3061, 4200, 4201, 4202);

DELETE FROM sys_menu
WHERE menu_id IN (3060, 3061, 4200, 4201, 4202);

DROP TABLE IF EXISTS expert_business_context_snapshot;
DROP TABLE IF EXISTS expert_task_conflict_confirmation;

COMMIT;
