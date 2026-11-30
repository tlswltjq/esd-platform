package com.stove.payment.api.controller.dto;

import com.stove.payment.core.domain.ApprovalClosureRecord;
import com.stove.payment.core.domain.PaymentApprovalStatus;
import com.stove.payment.core.domain.PaymentStatus;

public record ApprovalClosureResponse(String approvalId, String orderNo, String paymentId, PaymentApprovalStatus approvalStatus,
        PaymentStatus paymentStatus, ApprovalClosureRecordResponse closure) {
    public static ApprovalClosureResponse from(ApprovalClosureRecord record) {
        return new ApprovalClosureResponse(record.closure().approvalId(), record.orderNo(), record.paymentId(), record.approvalStatus(),
                record.paymentStatus(), ApprovalClosureRecordResponse.from(record.closure()));
    }
}
