package com.esd.payment.api

import com.esd.payment.application.RelayOutbox
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled

// Presentation 레이어. HTTP 요청 대신 시간이 Business를 호출한다.
// 회차가 끝나고 payment.outbox.interval마다 outbox에 쌓인 것을 전달한다.
// 스케줄러 스레드는 하나라 회차가 겹치지 않는다. payment.outbox.enabled=false면 이 빈을 만들지 않는다.
// 인스턴스가 여럿이어도 된다. 행을 잠그고 가져가서 같은 건을 두 인스턴스가 함께 보내지 않는다.
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty("payment.outbox.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler(
    private val relayOutbox: RelayOutbox,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${payment.outbox.interval:1s}")
    fun run() {
        try {
            val delivered = relayOutbox.execute()
            if (delivered > 0) {
                log.info("outbox 전달: {}건", delivered)
            }
        } catch (e: Exception) {
            // 다음 회차에 다시 시도한다.
            log.error("outbox 전달 중 예상하지 못한 오류", e)
        }
    }
}
