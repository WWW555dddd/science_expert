-- 移除专家服务时段的每周承接上限（MySQL 8+，可重复执行）。
USE science_expert;

DELIMITER //
DROP PROCEDURE IF EXISTS remove_expert_weekly_capacity//
CREATE PROCEDURE remove_expert_weekly_capacity()
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'expert_schedule'
          AND column_name = 'weekly_capacity'
    ) THEN
        ALTER TABLE expert_schedule DROP COLUMN weekly_capacity;
    END IF;
END//
DELIMITER ;

CALL remove_expert_weekly_capacity();
DROP PROCEDURE remove_expert_weekly_capacity;
