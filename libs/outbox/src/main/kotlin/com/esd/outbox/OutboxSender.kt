package com.esd.outbox

// outbox의 한 건을 밖으로 보내는 port다. 서비스가 구현한다(storage의 KafkaOutboxSender).
// 어디로 보내는지(topic)는 구현이 정한다.
// 받는 쪽은 같은 것을 두 번 받아도 한 번 받은 것과 같아야 한다(at-least-once).
// 받는 쪽의 답은 돌려주지 않는다. 결과가 필요하면 받는 쪽이 결과 이벤트를 발행한다.
interface OutboxSender {
    // 예외 없이 끝나면 보낸 것이다.
    // broker에 닿지 못했거나 타임아웃이면 OutboxUnavailableException을 던진다. 간격을 늘려 다시 보낸다.
    // 다시 보내지 않는 실패는 없다. Kafka에는 받는 쪽의 거절이 없어서, 받을 수 없는 메시지는 받는 쪽이 처리한다.
    fun send(message: OutboxMessage)
}
