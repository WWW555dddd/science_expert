-- 移除工单评价中的独立“核准处置建议”功能及信用处置收件箱。
-- expert_service_exchange 仍供报告、换人和安排回执使用，因此只删除 CREDIT 类型数据。
USE science_expert;

START TRANSACTION;

DROP VIEW IF EXISTS expert_service_credit_suggestion;

DELETE FROM expert_service_exchange WHERE source_kind = 'CREDIT';
DELETE FROM expert_service_credit_entry
WHERE kind IN ('SUGGESTION_APPROVED', 'SUGGESTION_SENT', 'SUGGESTION_EFFECTIVE');
DELETE FROM expert_service_timeline
WHERE event_type IN ('SUGGESTION_APPROVED', 'SUGGESTION_SENT', 'SUGGESTION_EFFECTIVE');
DELETE FROM expert_service_workflow_event
WHERE event_type IN ('SUGGESTION_APPROVED', 'SUGGESTION_SENT', 'SUGGESTION_EFFECTIVE');

UPDATE expert_service_order
SET evaluation_status = 'REVIEWED',
    version = version + 1,
    update_time = CURRENT_TIMESTAMP
WHERE evaluation_status = 'DISPOSITION_PENDING';

DELETE rm
FROM sys_role_menu rm
JOIN sys_menu m ON m.menu_id = rm.menu_id
WHERE m.perms = 'expert:service:credit:sync';
DELETE FROM sys_menu WHERE perms = 'expert:service:credit:sync';

COMMIT;

DELIMITER //
DROP PROCEDURE IF EXISTS remove_credit_suggestion_column//
CREATE PROCEDURE remove_credit_suggestion_column(IN target_column VARCHAR(64))
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'expert_service_evaluation'
          AND column_name = target_column
    ) THEN
        SET @drop_column_sql = CONCAT(
            'ALTER TABLE expert_service_evaluation DROP COLUMN `',
            target_column,
            '`'
        );
        PREPARE drop_column_statement FROM @drop_column_sql;
        EXECUTE drop_column_statement;
        DEALLOCATE PREPARE drop_column_statement;
    END IF;
END//
DELIMITER ;

CALL remove_credit_suggestion_column('suggestion');
CALL remove_credit_suggestion_column('suggestion_grounds');
CALL remove_credit_suggestion_column('approved_by');
CALL remove_credit_suggestion_column('suggestion_status');
CALL remove_credit_suggestion_column('receipt');
DROP PROCEDURE remove_credit_suggestion_column;

SELECT COUNT(*) AS remaining_credit_exchange_rows
FROM expert_service_exchange
WHERE source_kind = 'CREDIT';
