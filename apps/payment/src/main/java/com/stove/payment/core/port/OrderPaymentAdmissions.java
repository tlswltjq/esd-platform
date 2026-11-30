package com.stove.payment.core.port;

import com.stove.payment.core.domain.OrderAdmissionFailure;
import com.stove.payment.core.domain.FailedOrderAdmission;
import com.stove.payment.core.domain.OrderAdmission;
import com.stove.payment.core.domain.OrderAdmissionRequest;
import java.util.Optional;

public interface OrderPaymentAdmissions {
    Optional<OrderAdmission> admit(OrderAdmissionRequest request);
    FailedOrderAdmission fail(OrderAdmissionFailure request);
}
