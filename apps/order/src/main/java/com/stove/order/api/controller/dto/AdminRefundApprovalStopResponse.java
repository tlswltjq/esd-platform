package com.stove.order.api.controller.dto;

import com.stove.order.core.domain.RefundApprovalStopView;
import java.time.Instant;

public record AdminRefundApprovalStopResponse(RefundApprovalStopResponse record, Instant restorationRequestedAt, Instant restoredAt,
        Instant reopenedAt, String nextReviewId) {
    public static AdminRefundApprovalStopResponse from(RefundApprovalStopView view) {
        return view==null ? null : new AdminRefundApprovalStopResponse(RefundApprovalStopResponse.from(view.record()),view.restorationRequestedAt(),view.restoredAt(),view.reopenedAt(),view.nextReviewId());
    }
}
