-- 工单评价接入画像与低分风险管理的平台侧补充（MySQL 8+，可重复执行）。
-- 工单相关表由 backend/sql/expert-service/service.sql 维护；本脚本不重复定义。
USE science_expert;

DELIMITER //
DROP PROCEDURE IF EXISTS add_service_feedback_column_if_missing//
CREATE PROCEDURE add_service_feedback_column_if_missing(
    IN target_table VARCHAR(64),
    IN target_column VARCHAR(64),
    IN column_definition VARCHAR(1000)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = target_table
          AND column_name = target_column
    ) THEN
        SET @service_feedback_ddl = CONCAT(
            'ALTER TABLE `', target_table, '` ADD COLUMN `',
            target_column, '` ', column_definition
        );
        PREPARE service_feedback_statement FROM @service_feedback_ddl;
        EXECUTE service_feedback_statement;
        DEALLOCATE PREPARE service_feedback_statement;
    END IF;
END//
DELIMITER ;

CREATE TABLE IF NOT EXISTS sys_dept (
    dept_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '部门ID',
    parent_id BIGINT DEFAULT 0 COMMENT '父部门ID',
    ancestors VARCHAR(50) DEFAULT '' COMMENT '祖级列表',
    dept_name VARCHAR(30) DEFAULT '' COMMENT '部门名称',
    order_num INT DEFAULT 0 COMMENT '显示顺序',
    leader VARCHAR(20) DEFAULT NULL,
    phone VARCHAR(11) DEFAULT NULL,
    email VARCHAR(50) DEFAULT NULL,
    status CHAR(1) DEFAULT '0',
    del_flag CHAR(1) DEFAULT '0',
    create_by VARCHAR(64) DEFAULT '',
    create_time DATETIME DEFAULT NULL,
    update_by VARCHAR(64) DEFAULT '',
    update_time DATETIME DEFAULT NULL,
    PRIMARY KEY (dept_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='部门表';

INSERT IGNORE INTO sys_dept
    (dept_id, parent_id, ancestors, dept_name, order_num, status, del_flag,
     create_by, create_time)
VALUES
    (100, 0, '0', '科技保险专家平台', 0, '0', '0', 'admin', NOW());

CALL add_service_feedback_column_if_missing('sys_user', 'dept_id',
    "BIGINT DEFAULT NULL COMMENT '部门ID' AFTER user_id");
UPDATE sys_user SET dept_id = 100 WHERE dept_id IS NULL;

CALL add_service_feedback_column_if_missing('expert_risk_review',
    'credit_delta', "INT DEFAULT NULL COMMENT '来源工单评价积分变化'");

DROP PROCEDURE add_service_feedback_column_if_missing;

INSERT IGNORE INTO sys_menu
    (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
     is_frame, is_cache, menu_type, visible, status, perms, icon, create_by,
     create_time, update_by, update_time, remark)
VALUES
    (4301, '读取工单画像评价', 4300, 1, '', NULL, '', '', 1, 0, 'F', '0', '0',
     'expert:service:profile:read', '#', 'admin', NOW(), '', NULL,
     '读取当前机构内专家有效工单评价');

INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
VALUES
    (1, 4301),
    (1001, 4301),
    (1002, 4301),
    (1003, 4301);

-- 将画像评价和风险审核并入审核中心，便于独立审核角色处理。
UPDATE sys_menu
SET parent_id = 3500, order_num = 5
WHERE menu_id = 4120;

UPDATE sys_menu
SET parent_id = 3500, order_num = 6
WHERE menu_id = 4130;

INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
VALUES
    (1002, 4120),
    (1002, 4130);

UPDATE sys_menu
SET remark = '只读查看专家有效档案、画像、时间、冲突说明和工单履约评价'
WHERE menu_id = 4300;

INSERT IGNORE INTO sys_role
    (role_id, role_name, role_key, role_sort, data_scope, status, del_flag,
     create_by, create_time, remark)
VALUES
    (1003, '业务经办人员', 'business_operator', 30, '1', '0', '0',
     'system', NOW(), '专家资料只读查询、服务工单受理与本次任务经办');

UPDATE sys_role
SET role_name = '业务经办人员',
    remark = '专家资料只读查询、服务工单受理与本次任务经办'
WHERE role_id = 1003;

-- business_operator 是唯一业务经办角色。
INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
VALUES
    (1003, 74500),
    (1003, 74501),
    (1003, 74506);

INSERT IGNORE INTO sys_user_role(user_id, role_id)
SELECT user_id, 1003 FROM sys_user_role WHERE role_id = 74101;

INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
SELECT 1003, menu_id FROM sys_role_menu WHERE role_id = 74101;

DELETE FROM sys_user_role WHERE role_id = 74101;
DELETE FROM sys_role_menu WHERE role_id = 74101;
DELETE FROM sys_role WHERE role_id = 74101 AND role_key = 'service_caseworker';
