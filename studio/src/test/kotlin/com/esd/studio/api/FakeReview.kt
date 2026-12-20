package com.esd.studio.api

import com.esd.studio.TestKafka
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer

// review 서비스 자리에 세우는 가짜다. Kafka topic studio.review-requested를 읽어 받은 메시지를 모두 기록한다.
// 테스트 JVM에 하나만 뜬다. 처음 쓸 때 읽기 시작하고, group이 처음이라 topic의 처음부터 읽는다.
// 거절은 스스로 하지 않는다. 테스트가 review 대신 거절 이벤트를 발행한다(StudioClient.publishReviewRequestRejected).
object FakeReview {
    class Received(val topic: String, val key: String?, val headers: Map<String, String>, val body: String)

    val received = CopyOnWriteArrayList<Received>()

    // true면 심사 요청의 발행이 실패한다(TestOutboxSender). broker에 닿지 못하는 상황이다.
    @Volatile
    var failPublish: Boolean = false

    // 읽은 메시지의 event-id(outbox 행 id).
    private val consumed = ConcurrentHashMap.newKeySet<String>()

    init {
        Thread(::consume, "fake-review-consumer").apply { isDaemon = true }.start()
    }

    fun reset() {
        failPublish = false
        received.clear()
    }

    // 그 심사 요청 id가 본문에 있는 메시지들.
    fun receivedFor(reviewRequestId: String): List<Received> = received.filter { it.body.contains("\"$reviewRequestId\"") }

    // 그 event-id의 메시지를 읽을 때까지 기다린다(10초까지).
    fun awaitConsumed(eventId: String) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (eventId !in consumed && System.nanoTime() < deadline) {
            Thread.sleep(5)
        }
    }

    private fun consume() {
        val props = mapOf<String, Any>(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to TestKafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "fake-review",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
        )
        KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
            consumer.subscribe(listOf("studio.review-requested"))
            while (true) {
                consumer.poll(Duration.ofMillis(100)).forEach { record ->
                    val headers = record.headers().associate { it.key() to String(it.value(), Charsets.UTF_8) }
                    received.add(Received(record.topic(), record.key(), headers, record.value()))
                    headers["event-id"]?.let { consumed.add(it) }
                }
            }
        }
    }
}
