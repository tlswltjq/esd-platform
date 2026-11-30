package com.stove.order.api.controller.dto;

import com.stove.order.core.domain.RefundApprovalStopRecord;
import java.time.Instant;

public record RefundApprovalStopResponse(String requestId, String refundId, String reviewId, String operatorSubject, String reason, Instant receivedAt) {
    public static RefundApprovalStopResponse from(RefundApprovalStopRecord record) {
        return new RefundApprovalStopResponse(record.requestId(),record.refundId(),record.reviewId(),record.operatorSubject(),record.reason(),record.receivedAt());
    }
}
