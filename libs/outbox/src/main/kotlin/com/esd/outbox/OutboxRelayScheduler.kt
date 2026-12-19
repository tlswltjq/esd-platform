package com.esd.outbox

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled

// 회차가 끝나고 esd.outbox.interval마다 outbox에 쌓인 것을 전달한다.
// scheduler thread는 하나라 회차가 겹치지 않는다. esd.outbox.enabled=false면 이 bean을 만들지 않는다.
// 인스턴스가 여럿이어도 된다. 행을 잠그고 가져가서 같은 건을 두 인스턴스가 함께 보내지 않는다.
class OutboxRelayScheduler(
    private val outboxRelay: OutboxRelay,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${esd.outbox.interval:1s}")
    fun run() {
        try {
            val delivered = outboxRelay.run()
            if (delivered > 0) {
                log.info("outbox 전달: {}건", delivered)
            }
        } catch (e: Exception) {
            // 다음 회차에 다시 시도한다.
            log.error("outbox 전달 중 예상하지 못한 오류", e)
        }
    }
}
