package com.esd.outbox

// outbox의 한 건을 밖으로 보내는 port다. 서비스가 구현한다(storage의 KafkaOutboxSender).
// 어디로 보내는지(topic)는 구현이 정한다.
// 받는 쪽은 같은 것을 두 번 받아도 한 번 받은 것과 같아야 한다(at-least-once).
// 받는 쪽의 답은 돌려주지 않는다. 결과가 필요하면 받는 쪽이 결과 이벤트를 발행한다.
interface OutboxSender {
    // 예외 없이 끝나면 보낸 것이다.
    //   broker에 닿지 못함, 타임아웃                 -> OutboxUnavailableException. 간격을 늘려 다시 보낸다.
    //   다시 보내도 결과가 같은 거절(HTTP 전달의 4xx) -> OutboxRejectedException. 다시 보내지 않는다. Kafka 발행에는 없다.
    fun send(message: OutboxMessage)
}
