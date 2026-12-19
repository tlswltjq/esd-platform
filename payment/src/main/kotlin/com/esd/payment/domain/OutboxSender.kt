package com.esd.payment.domain

// outbox의 한 건을 받는 쪽에 보내는 port다. 구현은 Data Access에 있다(storage의 HttpOutboxSender).
// 받는 쪽은 같은 것을 두 번 받아도 한 번 받은 것과 같아야 한다(at-least-once).
interface OutboxSender {
    //   받는 쪽이 4xx로 거절했다          -> OutboxRejectedException
    //   연결 실패, 타임아웃, 5xx          -> OutboxUnavailableException
    fun send(message: OutboxMessage)
}
