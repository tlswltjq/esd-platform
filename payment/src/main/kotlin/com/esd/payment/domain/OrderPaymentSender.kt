package com.esd.payment.domain

// order 서비스에 결제의 시작(admission)을 보내는 port다. 구현은 Data Access에 있다(storage의 HttpOrderPaymentSender).
// paymentId에 멱등하다. 같은 요청을 다시 보내도 된다. 결제의 결과는 outbox로 전달한다(OutboxSender).
interface OrderPaymentSender {
    // 결제 전. 그 구매자의 주문을 이 결제의 몫으로 잡아 두고(PAYMENT_PROCESSING) 결제할 금액을 받는다.
    //   없는 주문, 남의 주문  -> OrderNotFoundException
    //   만료된 주문          -> OrderExpiredException
    //   그 밖의 거절         -> OrderNotPayableException
    //   호출 실패            -> OrderUnavailableException
    // replaces는 이 결제가 대신하는 취소된 앞 결제들이다. 주문이 아직 그 가운데 하나의 몫이면 order가 이 결제로 바꿔 잡는다. 없으면 빈 목록이다.
    fun admit(paymentId: PaymentId, orderId: OrderId, buyerId: AccountId, replaces: List<PaymentId>): OrderAdmission
}
