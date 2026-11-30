-- 超级管理员排除服务管理，保留其他审核和业务查询菜单（MySQL 8+，可重复执行）。
USE science_expert;

DELETE FROM sys_role_menu
WHERE role_id = 1
  AND menu_id IN (74500, 74501);

INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
VALUES
    (1, 3500),
    (1, 3510),
    (1, 3520),
    (1, 3530),
    (1, 3540),
    (1, 3511),
    (1, 3512),
    (1, 4120),
    (1, 4130),
    (1, 4300),
    (1, 4301),
    (1002, 3540),
    (1002, 4120),
    (1002, 4130),
    (1003, 4300),
    (1003, 4301);
