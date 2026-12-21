package com.esd.studio

import org.apache.kafka.clients.admin.Admin
import org.apache.kafka.clients.admin.AdminClientConfig
import org.apache.kafka.clients.admin.OffsetSpec
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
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
        EmbeddedKafkaKraftBroker(
            1, 1,
            "review.review-decided", "studio.review-requested", "review.review-request-rejected",
            "studio.release-requested", "catalog.release-completed", "catalog.release-rejected",
        ).also { it.afterPropertiesSet() }
    }

    val bootstrapServers: String get() = broker.brokersAsString

    private val template: KafkaTemplate<String, String> by lazy {
        KafkaTemplate(DefaultKafkaProducerFactory(KafkaTestUtils.producerProps(broker), StringSerializer(), StringSerializer()))
    }

    private val admin: Admin by lazy { Admin.create(mapOf<String, Any>(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers)) }

    // 다른 서비스 대신 테스트가 발행한다. broker가 받았다고 답할 때까지 기다린다.
    fun publish(topic: String, key: String?, value: String) {
        template.send(ProducerRecord(topic, key, value)).get()
    }

    // studio가 그 topic에 지금까지 발행된 것을 모두 읽을 때까지 기다린다(10초까지). 다 읽었으면 true다.
    // consumer group "studio"가 commit한 위치가 topic의 끝에 닿았는지를 본다. 넘긴 메시지도 읽은 것으로 센다.
    fun awaitConsumed(topic: String): Boolean {
        val partition = TopicPartition(topic, 0)
        val deadline = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < deadline) {
            val end = admin.listOffsets(mapOf(partition to OffsetSpec.latest())).all().get().getValue(partition).offset()
            val committed = admin.listConsumerGroupOffsets("studio").partitionsToOffsetAndMetadata().get()[partition]?.offset() ?: 0
            if (committed >= end) {
                return true
            }
            Thread.sleep(20)
        }
        return false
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
