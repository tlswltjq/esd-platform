package com.esd.order

import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.EmbeddedKafkaBroker
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker
import org.springframework.kafka.test.utils.KafkaTestUtils
import org.springframework.test.context.DynamicPropertyRegistrar

// 테스트용 Kafka. Docker 없이 도는 embedded broker(KRaft)를 테스트 JVM에 하나 띄운다. 처음 쓸 때 뜬다.
object TestKafka {
    private val broker: EmbeddedKafkaBroker by lazy {
        EmbeddedKafkaKraftBroker(1, 1, "payment.payment-result", "order.order-paid").also { it.afterPropertiesSet() }
    }

    val bootstrapServers: String get() = broker.brokersAsString

    private val template: KafkaTemplate<String, String> by lazy {
        KafkaTemplate(DefaultKafkaProducerFactory(KafkaTestUtils.producerProps(broker), StringSerializer(), StringSerializer()))
    }

    // 다른 서비스 대신 테스트가 발행한다. broker가 받았다고 답할 때까지 기다린다.
    fun publish(topic: String, key: String?, value: String) {
        template.send(ProducerRecord(topic, key, value)).get()
    }

    // 그 topic에 지금까지 들어온 메시지를 처음부터 모두 읽는다. 없는 topic이면 빈 목록이다.
    fun read(topic: String): List<org.apache.kafka.clients.consumer.ConsumerRecord<String, String>> {
        val props = mapOf<String, Any>(org.apache.kafka.clients.consumer.ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers)
        val deserializer = org.apache.kafka.common.serialization.StringDeserializer()
        org.apache.kafka.clients.consumer.KafkaConsumer(props, deserializer, deserializer).use { consumer ->
            val partitions = (consumer.listTopics()[topic] ?: return emptyList())
                .map { org.apache.kafka.common.TopicPartition(topic, it.partition()) }
            consumer.assign(partitions)
            consumer.seekToBeginning(partitions)
            val end = consumer.endOffsets(partitions)
            val records = mutableListOf<org.apache.kafka.clients.consumer.ConsumerRecord<String, String>>()
            while (partitions.any { consumer.position(it) < end.getValue(it) }) {
                consumer.poll(java.time.Duration.ofMillis(200)).forEach { records.add(it) }
            }
            return records
        }
    }
}

// 모든 테스트의 서비스가 embedded broker에 붙게 한다. 테스트 source에만 있고 component scan으로 등록된다.
@Configuration(proxyBeanMethods = false)
class TestKafkaConfiguration {
    @Bean
    fun testKafkaBootstrapServers(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("spring.kafka.bootstrap-servers") { TestKafka.bootstrapServers }
    }
}
