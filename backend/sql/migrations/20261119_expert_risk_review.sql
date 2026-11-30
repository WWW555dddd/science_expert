-- 风险预警审核（MySQL 8+，可重复执行）。
USE science_expert;

CREATE TABLE IF NOT EXISTS expert_risk_review (
    risk_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '风险预警ID',
    evidence_id BIGINT DEFAULT NULL COMMENT '来源服务证据ID',
    source_event_id VARCHAR(128) NOT NULL COMMENT '来源事件幂等键',
    expert_user_id BIGINT NOT NULL COMMENT '专家用户ID',
    risk_type VARCHAR(32) NOT NULL COMMENT 'COMPLAINT/LOW_EVALUATION/CREDIT_WARNING',
    severity VARCHAR(16) NOT NULL COMMENT 'LOW/MEDIUM/HIGH',
    title VARCHAR(255) NOT NULL COMMENT '风险标题',
    summary VARCHAR(2000) DEFAULT NULL COMMENT '风险摘要',
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/ACKNOWLEDGED/DISMISSED/CANCELLED',
    reviewer_id BIGINT DEFAULT NULL,
    reviewer_name VARCHAR(64) DEFAULT NULL,
    review_comment VARCHAR(2000) DEFAULT NULL,
    source_system VARCHAR(128) NOT NULL,
    source_kind VARCHAR(32) NOT NULL DEFAULT 'EXTERNAL',
    occurred_at DATETIME DEFAULT NULL,
    version INT NOT NULL DEFAULT 0,
    create_time DATETIME DEFAULT NULL,
    update_time DATETIME DEFAULT NULL,
    resolved_time DATETIME DEFAULT NULL,
    PRIMARY KEY (risk_id),
    UNIQUE KEY uk_risk_source_type (source_event_id, risk_type),
    KEY idx_risk_expert_status (expert_user_id, status, create_time),
    CONSTRAINT fk_risk_evidence FOREIGN KEY (evidence_id)
        REFERENCES expert_service_evidence(evidence_id) ON DELETE CASCADE,
    CONSTRAINT fk_risk_expert FOREIGN KEY (expert_user_id)
        REFERENCES expert_profile(user_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='投诉低评价和信用预警审核';

INSERT IGNORE INTO sys_menu
    (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
     is_frame, is_cache, menu_type, visible, status, perms, icon, create_by,
     create_time, update_by, update_time, remark)
VALUES
    (4130, '风险预警审核', 4100, 3, 'risk-review', 'expert/risk-review/index',
     '', 'ExpertRiskReview', 1, 0, 'C', '0', '0',
     'expert:risk-review:review', 'message', 'admin', NOW(), '', NULL,
     '投诉、低评价和信用预警审核');

INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
VALUES
    (1, 4130), (1002, 4130);
