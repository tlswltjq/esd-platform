package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.Payment
import com.esd.payment.domain.PaymentReader
import org.springframework.stereotype.Service

// Business 레이어. 구매자가 자기 결제 하나를 읽는다.
// 조회 한 번이라 트랜잭션을 열지 않는다.
@Service
class GetMyPayment(
    private val paymentReader: PaymentReader,
) {
    fun execute(accountId: AccountId, rawPaymentId: String): Payment = paymentReader.get(accountId, rawPaymentId)
}
