package com.esd.outbox

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.context.annotation.Bean
import org.springframework.kafka.core.KafkaTemplate

// spring-kafka를 의존성에 더한 서비스에 KafkaOutboxPublisher를 등록한다.
// 더하지 않은 서비스에서는 이 설정이 통째로 빠진다. KafkaTemplate은 Spring Boot가 spring.kafka.* 설정으로 만든다.
@AutoConfiguration(afterName = ["org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"])
@ConditionalOnClass(KafkaTemplate::class)
class OutboxKafkaAutoConfiguration {
    @Bean
    @ConditionalOnBean(KafkaTemplate::class)
    fun kafkaOutboxPublisher(kafkaTemplate: KafkaTemplate<String, String>): KafkaOutboxPublisher = KafkaOutboxPublisher(kafkaTemplate)
}
