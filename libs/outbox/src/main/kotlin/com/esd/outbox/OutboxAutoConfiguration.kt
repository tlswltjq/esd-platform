package com.esd.outbox

import java.time.Clock
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.transaction.support.TransactionTemplate

// 이 library를 classpath에 둔 서비스에 outbox의 bean을 등록한다(Spring Boot 자동 설정).
// 서비스의 component scan 범위(com.esd.<서비스>) 밖이라 여기서 직접 만든다.
// 서비스가 줄 것: OutboxSender 구현 bean 하나, table outbox, JdbcClient와 TransactionTemplate(Spring Boot가 만든다).
// 설정: esd.outbox.enabled(기본 true, 주기 실행 여부), esd.outbox.interval(기본 1s).
@AutoConfiguration
class OutboxAutoConfiguration {
    @Bean
    fun outboxStore(jdbcClient: JdbcClient, outboxInstantDeliverer: ObjectProvider<OutboxInstantDeliverer>): OutboxStore =
        OutboxStore(jdbcClient) { outboxInstantDeliverer.getIfAvailable() }

    // 주기 실행(esd.outbox.enabled)과 상관없이 항상 등록한다. 서비스가 내려갈 때 Spring이 close를 호출해 전달 thread를 닫는다.
    @Bean
    fun outboxInstantDeliverer(outboxDeliverer: OutboxDeliverer, transactionTemplate: TransactionTemplate, clock: Clock): OutboxInstantDeliverer =
        OutboxInstantDeliverer(outboxDeliverer, transactionTemplate, clock)

    @Bean
    fun outboxDeliverer(outboxStore: OutboxStore, outboxSender: OutboxSender, clock: Clock): OutboxDeliverer =
        OutboxDeliverer(outboxStore, outboxSender, clock)

    @Bean
    fun outboxRelay(outboxDeliverer: OutboxDeliverer, transactionTemplate: TransactionTemplate, clock: Clock): OutboxRelay =
        OutboxRelay(outboxDeliverer, transactionTemplate, clock)

    // 서비스에 Micrometer가 있을 때만 지표를 등록한다. Spring Boot가 MeterBinder bean을 registry에 연결한다.
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["io.micrometer.core.instrument.MeterRegistry"])
    class Metrics {
        @Bean
        fun outboxMetrics(outboxStore: OutboxStore, clock: Clock): OutboxMetrics = OutboxMetrics(outboxStore, clock)
    }

    // false면 relay를 주기 실행하지 않는다. outbox에는 계속 쌓이고, commit 직후의 즉시 전달(OutboxInstantDeliverer)만 남는다.
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty("esd.outbox.enabled", havingValue = "true", matchIfMissing = true)
    class Scheduling {
        @Bean
        fun outboxRelayScheduler(outboxRelay: OutboxRelay): OutboxRelayScheduler = OutboxRelayScheduler(outboxRelay)
    }
}
