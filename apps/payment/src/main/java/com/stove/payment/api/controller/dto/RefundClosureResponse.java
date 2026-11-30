package com.stove.payment.api.controller.dto;

import com.stove.payment.core.domain.RefundClosureRecord;
import com.stove.payment.core.domain.RefundExecutionStatus;
import java.time.Instant;

public record RefundClosureResponse(String attemptId, String refundId, String orderNo, String paymentId,
        RefundExecutionStatus executionStatus, Instant refundConfirmedAt, String refundConfirmationSource, RefundClosureRecordResponse closure) {
    public static RefundClosureResponse from(RefundClosureRecord record) {
        return new RefundClosureResponse(record.closure().attemptId(), record.refundId(), record.orderNo(), record.paymentId(),
                record.executionStatus(), record.refundConfirmedAt(), record.refundConfirmationSource(),
                RefundClosureRecordResponse.from(record.closure()));
    }
}
