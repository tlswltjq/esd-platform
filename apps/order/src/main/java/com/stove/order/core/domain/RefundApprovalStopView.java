package com.stove.order.core.domain;

import java.time.Instant;

public record RefundApprovalStopView(RefundApprovalStopRecord record, Instant restorationRequestedAt,
        Instant restoredAt, Instant reopenedAt, String nextReviewId) { }
