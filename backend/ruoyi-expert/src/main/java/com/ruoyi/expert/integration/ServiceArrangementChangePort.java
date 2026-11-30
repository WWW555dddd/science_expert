package com.ruoyi.expert.integration;

import java.time.LocalDateTime;

/** 课题二接收调整请求并按 requestId 去重。可同步回执或通过受信接入适配器异步回传。 */
public interface ServiceArrangementChangePort {
    record Request(String requestId, String orderId, long organizationId, String taskId, String divisionVersion,
            String nodeCode, LocalDateTime requestedEnd) {
    }

    record Receipt(String eventId, String requestId, String orderId, long organizationId, String baseVersion,
            String divisionVersion, String nodeCode, LocalDateTime approvedEnd, String approvedScope, String status,
            String reason) {
        public Receipt(String eventId, String requestId, String orderId, long organizationId, String baseVersion,
                String divisionVersion, String nodeCode, LocalDateTime approvedEnd, String approvedScope) {
            this(eventId, requestId, orderId, organizationId, baseVersion, divisionVersion, nodeCode, approvedEnd,
                    approvedScope, null, null);
        }
    }

    Receipt request(Request request);
}
