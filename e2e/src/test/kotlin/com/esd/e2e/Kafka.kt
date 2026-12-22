package com.esd.e2e

import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.kafka.test.EmbeddedKafkaBroker
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker
import java.time.Duration
import java.util.concurrent.TimeUnit

// 테스트용 Kafka. Docker 없이 도는 embedded broker(KRaft)를 테스트 JVM에 하나 띄운다. 서비스 프로세스가 여기에 붙는다.
object Kafka {
    const val PAYMENT_RESULT = "payment.payment-result"

    // order가 넘긴 결제 결과를 보관하는 dead letter topic.
    const val PAYMENT_RESULT_DLT = "payment.payment-result.dlt"

    // order가 주문이 PAID가 됐다고 발행하는 topic.
    const val ORDER_PAID = "order.order-paid"

    private val broker: EmbeddedKafkaBroker by lazy {
        EmbeddedKafkaKraftBroker(1, 1, PAYMENT_RESULT, PAYMENT_RESULT_DLT, ORDER_PAID).also { it.afterPropertiesSet() }
    }

    val bootstrapServers: String get() = broker.brokersAsString

    // topic에 지금까지 쌓인 것을 처음부터 끝까지 읽는다.
    fun read(topic: String): List<ConsumerRecord<String, String>> {
        val properties = mapOf<String, Any>("bootstrap.servers" to bootstrapServers)
        KafkaConsumer(properties, StringDeserializer(), StringDeserializer()).use { consumer ->
            val partitions = consumer.partitionsFor(topic).map { TopicPartition(topic, it.partition()) }
            consumer.assign(partitions)
            consumer.seekToBeginning(partitions)
            val ends = consumer.endOffsets(partitions)
            val records = mutableListOf<ConsumerRecord<String, String>>()
            while (partitions.any { consumer.position(it) < ends.getValue(it) }) {
                records += consumer.poll(Duration.ofMillis(200))
            }
            return records
        }
    }

    fun publish(topic: String, key: String, value: String) {
        val properties = mapOf<String, Any>("bootstrap.servers" to bootstrapServers)
        KafkaProducer(properties, StringSerializer(), StringSerializer()).use { producer ->
            producer.send(ProducerRecord(topic, key, value)).get(10, TimeUnit.SECONDS)
        }
    }

    // 그 consumer group이 topic의 끝까지 읽고 commit했는가. 넘긴(dead letter로 보낸) 메시지도 읽은 것으로 센다.
    fun consumedAll(group: String, topic: String): Boolean {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to bootstrapServers)).use { admin ->
            val committed = admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata().get(10, TimeUnit.SECONDS)
            KafkaConsumer(mapOf<String, Any>("bootstrap.servers" to bootstrapServers), StringDeserializer(), StringDeserializer()).use { consumer ->
                val partitions = consumer.partitionsFor(topic).map { TopicPartition(topic, it.partition()) }
                val ends = consumer.endOffsets(partitions)
                return partitions.all { (committed[it]?.offset() ?: 0L) >= ends.getValue(it) }
            }
        }
    }
}
