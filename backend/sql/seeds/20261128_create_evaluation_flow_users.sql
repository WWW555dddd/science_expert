-- 创建评价全流程所需的演示账号，密码均为 123456（MySQL 8+，可重复执行）。
USE science_expert;

START TRANSACTION;

INSERT IGNORE INTO sys_user
    (user_id, dept_id, user_name, nick_name, user_type, password,
     status, del_flag, pwd_update_date, create_by, create_time, remark)
VALUES
    (74004, 100, 'finance', '预算与费用初审人员', '00',
     '$2a$10$Ei7z7zNlaiR7PwM2ham.yu9GnnDRezSsqAiTHXr9by4VEWiq2BA9e',
     '0', '0', NOW(), 'admin', NOW(), '评价流程联调账号'),
    (74005, 100, 'customer', '需求方', '00',
     '$2a$10$Ei7z7zNlaiR7PwM2ham.yu9GnnDRezSsqAiTHXr9by4VEWiq2BA9e',
     '0', '0', NOW(), 'admin', NOW(), '评价流程联调账号'),
    (74006, 100, 'credit_manager', '评价与信用管理人员', '00',
     '$2a$10$Ei7z7zNlaiR7PwM2ham.yu9GnnDRezSsqAiTHXr9by4VEWiq2BA9e',
     '0', '0', NOW(), 'admin', NOW(), '评价流程联调账号'),
    (74007, 100, 'report_reviewer', '报告审核人员', '00',
     '$2a$10$Ei7z7zNlaiR7PwM2ham.yu9GnnDRezSsqAiTHXr9by4VEWiq2BA9e',
     '0', '0', NOW(), 'admin', NOW(), '评价流程联调账号');

INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT user_id, 74104 FROM sys_user WHERE user_name = 'finance';

INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT user_id, 74105 FROM sys_user WHERE user_name = 'customer';

INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT user_id, 74106 FROM sys_user WHERE user_name = 'credit_manager';

INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT user_id, 74107 FROM sys_user WHERE user_name = 'report_reviewer';

COMMIT;

SELECT u.user_id, u.user_name, u.nick_name, u.dept_id,
       GROUP_CONCAT(r.role_key ORDER BY r.role_id) role_keys
FROM sys_user u
LEFT JOIN sys_user_role ur ON ur.user_id = u.user_id
LEFT JOIN sys_role r ON r.role_id = ur.role_id
WHERE u.user_name IN ('finance', 'customer', 'credit_manager', 'report_reviewer')
GROUP BY u.user_id, u.user_name, u.nick_name, u.dept_id
ORDER BY u.user_id;
