package com.esd.order

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff

// Kafka에서 읽는 쪽(consumer)의 공통 설정.
@Configuration(proxyBeanMethods = false)
class KafkaConfiguration {
    // consumer가 예외를 던졌을 때의 처리다. 같은 메시지를 다시 읽는다. 간격은 1초에서 시작해 두 배씩 늘리고 30초를 넘지 않는다.
    // 횟수 제한은 없다. 넘기면 그 결과가 사라져 주문이 PAYMENT_PROCESSING으로 남기 때문이다.
    // 다시 읽어도 소용없는 것(받아들일 수 없는 결과)은 consumer가 예외를 던지지 않고 스스로 넘긴다.
    @Bean
    fun kafkaErrorHandler(): CommonErrorHandler =
        DefaultErrorHandler(ExponentialBackOff(1_000, 2.0).apply { maxInterval = 30_000 })
}
