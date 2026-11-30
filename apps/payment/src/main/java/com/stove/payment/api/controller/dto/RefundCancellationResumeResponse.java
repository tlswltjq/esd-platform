package com.stove.payment.api.controller.dto;

import com.stove.payment.core.domain.RefundCancellationResumeRecord;
import java.time.Instant;

public record RefundCancellationResumeResponse(String requestId, String attemptId, String holdId, Instant receivedAt) {
    public static RefundCancellationResumeResponse from(RefundCancellationResumeRecord record) {
        return new RefundCancellationResumeResponse(record.requestId(), record.attemptId(), record.holdId(), record.receivedAt());
    }
}
