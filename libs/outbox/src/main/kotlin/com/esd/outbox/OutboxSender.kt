package com.esd.outbox

// outbox의 한 건을 받는 쪽에 보내는 port다. 서비스가 구현한다(storage의 HttpOutboxSender).
// 받는 서비스, 경로, 인증은 구현이 정한다. Kafka로 바꿀 때도 이 구현을 교체한다.
// 받는 쪽은 같은 것을 두 번 받아도 한 번 받은 것과 같아야 한다(at-least-once).
interface OutboxSender {
    // 받는 쪽의 응답에서 서비스가 쓸 값을 문자열로 돌려준다. 쓸 값이 없으면 null이다.
    // 이 값은 OutboxListener.delivered의 reply로 넘어간다.
    //   받는 쪽이 4xx로 거절했다          -> OutboxRejectedException
    //   연결 실패, 타임아웃, 5xx          -> OutboxUnavailableException
    fun send(message: OutboxMessage): String?
}
