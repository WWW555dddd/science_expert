package com.ruoyi.expert.integration;

import com.ruoyi.expert.domain.ServiceCoordination.Proposal;
import com.ruoyi.expert.domain.ServiceCoordination.ReplacementRequest;

/** 接收外部安排服务的接续方案。接收方按 requestId 去重，可返回 null 表示待处理。 */
@FunctionalInterface
public interface ServiceCollaborationPort {
    Proposal request(ReplacementRequest request);

    /** All operations are idempotent for one request and plan; null means outcome unknown. */
    default com.ruoyi.expert.domain.ServiceCoordination.Confirmation confirm(ReplacementRequest request,
            Proposal proposal) {
        return null;
    }

    default com.ruoyi.expert.domain.ServiceCoordination.Confirmation query(ReplacementRequest request,
            Proposal proposal) {
        return null;
    }

    default boolean cancel(ReplacementRequest request) {
        return false;
    }
}
