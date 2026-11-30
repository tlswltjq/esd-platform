package com.stove.order.api.controller.dto;

import com.stove.order.core.domain.RefundRetryRecord;
import java.time.Instant;

public record RefundRetryResponse(String refundId, String previousAttemptId, Instant receivedAt) {
    public static RefundRetryResponse from(RefundRetryRecord record) {
        return new RefundRetryResponse(record.refundId(), record.previousAttemptId(), record.receivedAt());
    }
}
