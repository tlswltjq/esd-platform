package com.esd.payment

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.test.EmbeddedKafkaBroker
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker
import org.springframework.test.context.DynamicPropertyRegistrar

// 테스트용 Kafka. Docker 없이 도는 embedded broker(KRaft)를 테스트 JVM에 하나 띄운다. 처음 쓸 때 뜬다.
object TestKafka {
    private val broker: EmbeddedKafkaBroker by lazy {
        EmbeddedKafkaKraftBroker(1, 1, "payment.payment-result").also { it.afterPropertiesSet() }
    }

    val bootstrapServers: String get() = broker.brokersAsString
}

// 모든 테스트의 서비스가 embedded broker에 붙게 한다. 테스트 source에만 있고 component scan으로 등록된다.
@Configuration(proxyBeanMethods = false)
class TestKafkaConfiguration {
    @Bean
    fun testKafkaBootstrapServers(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("spring.kafka.bootstrap-servers") { TestKafka.bootstrapServers }
    }
}
