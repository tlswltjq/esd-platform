package com.stove.order.api.controller.dto;

import com.stove.order.core.domain.RefundReconsiderationRecord;
import java.time.Instant;

public record RefundReconsiderationResponse(String requestId, String refundId, String reviewId, String previousReviewId, long reviewNo, Instant receivedAt) {
    public static RefundReconsiderationResponse from(RefundReconsiderationRecord record) {
        return new RefundReconsiderationResponse(record.requestId(), record.refundId(), record.reviewId(), record.previousReviewId(), record.reviewNo(), record.receivedAt());
    }
}
