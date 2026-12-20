package com.esd.payment.api

import com.esd.payment.application.CancelStalePayments
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled

// Presentation 레이어. HTTP 요청 대신 시간이 Business를 호출한다.
// 기동 직후 한 번, 그 뒤로는 회차가 끝나고 payment.stale.interval마다 오래된 PROCESSING 결제를 취소한다.
// payment.stale.enabled=false면 이 빈을 만들지 않는다.
// 인스턴스가 여럿이어도 된다. 행을 잠그고 읽어서 같은 결제는 한 번만 취소된다.
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty("payment.stale.enabled", havingValue = "true", matchIfMissing = true)
class StalePaymentScheduler(
    private val cancelStalePayments: CancelStalePayments,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${payment.stale.interval:1m}")
    fun run() {
        try {
            val canceled = cancelStalePayments.execute()
            if (canceled > 0) {
                log.warn("오래된 PROCESSING 결제 취소: {}건", canceled)
            }
        } catch (e: Exception) {
            // 다음 회차에 다시 시도한다.
            log.error("오래된 결제 취소 중 예상하지 못한 오류", e)
        }
    }
}
