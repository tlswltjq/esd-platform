package com.esd.order.api

import com.esd.order.application.ExpireOrders
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled

// Presentation 레이어. HTTP 요청 대신 시간이 Business를 호출한다.
// 기동 직후 한 번, 그 뒤로는 회차가 끝나고 order.expiry.interval마다 만료 처리를 실행한다.
// 스케줄러 스레드는 하나라 회차가 겹치지 않는다. order.expiry.enabled=false면 이 빈을 만들지 않는다.
// 인스턴스가 여럿이어도 된다. 조건부 update 한 문장이라 같은 주문은 한 번만 바뀐다.
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty("order.expiry.enabled", havingValue = "true", matchIfMissing = true)
class OrderExpiryScheduler(
    private val expireOrders: ExpireOrders,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${order.expiry.interval:1m}")
    fun run() {
        try {
            val expired = expireOrders.execute()
            if (expired > 0) {
                log.info("주문 만료 처리: {}건", expired)
            }
        } catch (e: Exception) {
            // 다음 회차에 다시 시도한다.
            log.error("주문 만료 처리 중 예상하지 못한 오류", e)
        }
    }
}
