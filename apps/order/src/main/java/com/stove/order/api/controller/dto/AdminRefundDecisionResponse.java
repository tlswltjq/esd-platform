package com.stove.order.api.controller.dto;

import com.stove.order.core.domain.RefundReviewDecision;
import com.stove.order.core.domain.RefundReviewRecord;
import java.time.Instant;

public record AdminRefundDecisionResponse(String requestId, String refundId, String operatorSubject,
        RefundReviewDecision decision, String reason, Instant decidedAt) {
    public static AdminRefundDecisionResponse from(RefundReviewRecord record) {
        return record == null ? null : new AdminRefundDecisionResponse(record.requestId(), record.refundId(),
                record.operatorSubject(), record.decision(), record.reason(), record.decidedAt());
    }
}
