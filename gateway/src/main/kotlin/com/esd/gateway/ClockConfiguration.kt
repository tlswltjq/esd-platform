package com.esd.gateway

import java.time.Clock
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

// 지금 시각을 주는 Clock(시계) bean. 시각은 Instant.now(clock)으로 얻는다.
@Configuration(proxyBeanMethods = false)
class ClockConfiguration {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
