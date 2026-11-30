-- 将历史业务经办角色和字段统一为 business_operator（MySQL 8+，可重复执行）。
USE science_expert;

INSERT INTO sys_role
    (role_id, role_name, role_key, role_sort, data_scope, menu_check_strictly,
     status, del_flag, create_by, create_time, remark)
VALUES
    (1003, '业务经办人员', 'business_operator', 30, '1', 1,
     '0', '0', 'admin', NOW(),
     '专家资料只读查询、服务工单受理与本次任务经办')
ON DUPLICATE KEY UPDATE
    role_name = VALUES(role_name),
    role_key = VALUES(role_key),
    status = '0',
    del_flag = '0',
    remark = VALUES(remark);

INSERT IGNORE INTO sys_user_role(user_id, role_id)
SELECT user_id, 1003 FROM sys_user_role WHERE role_id = 74101;

INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
SELECT 1003, menu_id FROM sys_role_menu WHERE role_id = 74101;

DELETE FROM sys_user_role WHERE role_id = 74101;
DELETE FROM sys_role_menu WHERE role_id = 74101;
DELETE FROM sys_role WHERE role_id = 74101 AND role_key = 'service_caseworker';

DROP PROCEDURE IF EXISTS unify_business_operator_column;
DELIMITER $$
CREATE PROCEDURE unify_business_operator_column()
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'expert_service_preparation'
          AND column_name = 'caseworker_id'
    ) AND NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'expert_service_preparation'
          AND column_name = 'business_operator_id'
    ) THEN
        ALTER TABLE expert_service_preparation
            CHANGE COLUMN caseworker_id business_operator_id BIGINT NOT NULL;
    END IF;
END$$
DELIMITER ;

CALL unify_business_operator_column();
DROP PROCEDURE unify_business_operator_column;
