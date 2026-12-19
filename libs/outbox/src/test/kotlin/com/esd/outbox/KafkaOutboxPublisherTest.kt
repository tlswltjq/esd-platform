package com.esd.outbox

import java.time.Duration
import java.time.Instant
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.test.EmbeddedKafkaBroker
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker
import org.springframework.kafka.test.utils.KafkaTestUtils

// Docker 없이 도는 embedded broker(KRaft)에 실제로 발행하고 읽어 본다.
class KafkaOutboxPublisherTest {
    private val message = OutboxMessage(
        id = "obx_" + "a".repeat(32),
        type = "PAYMENT_RESULT",
        key = "ord_1",
        payload = """{"paymentId":"pay_1","outcome":"PAID"}""",
        createdAt = Instant.parse("2026-12-19T00:00:00.123456Z"),
        attempts = 0,
        nextAttemptAt = Instant.parse("2026-12-19T00:00:00.123456Z"),
        publishedAt = null,
        failedAt = null,
        failedStatus = null,
    )

    // key, payload, header(event-id, event-type, occurred-at)를 그대로 싣는다.
    @Test
    fun publishesKeyPayloadAndHeaders() {
        val publisher = KafkaOutboxPublisher(template(broker.brokersAsString))

        publisher.publish(TOPIC, message)

        val consumerProps = KafkaTestUtils.consumerProps(broker, "test", true)
        DefaultKafkaConsumerFactory(consumerProps, StringDeserializer(), StringDeserializer()).createConsumer().use { consumer ->
            broker.consumeFromAnEmbeddedTopic(consumer, TOPIC)
            val record = KafkaTestUtils.getSingleRecord(consumer, TOPIC, Duration.ofSeconds(10))
            assertEquals("ord_1", record.key())
            assertEquals(message.payload, record.value())
            assertEquals(message.id, header(record.headers().lastHeader(KafkaOutboxPublisher.EVENT_ID).value()))
            assertEquals("PAYMENT_RESULT", header(record.headers().lastHeader(KafkaOutboxPublisher.EVENT_TYPE).value()))
            assertEquals("2026-12-19T00:00:00.123456Z", header(record.headers().lastHeader(KafkaOutboxPublisher.OCCURRED_AT).value()))
        }
    }

    // broker에 닿지 못하면 OutboxUnavailableException이다. relay가 다시 시도한다.
    @Test
    fun unreachableBrokerIsUnavailable() {
        // 아무도 듣지 않는 주소.
        val publisher = KafkaOutboxPublisher(template("127.0.0.1:1", maxBlockMs = 500), Duration.ofSeconds(2))

        assertThrows(OutboxUnavailableException::class.java) { publisher.publish(TOPIC, message) }
    }

    private fun header(value: ByteArray): String = String(value, Charsets.UTF_8)

    private fun template(bootstrapServers: String, maxBlockMs: Int = 10_000): KafkaTemplate<String, String> {
        val props = mapOf<String, Any>(
            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers,
            ProducerConfig.MAX_BLOCK_MS_CONFIG to maxBlockMs,
        )
        return KafkaTemplate(DefaultKafkaProducerFactory(props, StringSerializer(), StringSerializer()))
    }

    companion object {
        private const val TOPIC = "payment.payment-result"
        private lateinit var broker: EmbeddedKafkaBroker

        @JvmStatic
        @BeforeAll
        fun startBroker() {
            broker = EmbeddedKafkaKraftBroker(1, 1, TOPIC)
            broker.afterPropertiesSet()
        }

        @JvmStatic
        @AfterAll
        fun stopBroker() {
            broker.destroy()
        }
    }
}
