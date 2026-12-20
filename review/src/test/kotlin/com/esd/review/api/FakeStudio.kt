package com.esd.review.api

import com.esd.review.TestKafka
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer

// studio 서비스 자리에 세우는 가짜다. review가 발행하는 topic 둘(review.review-decided, review.review-request-rejected)을 읽어
// 받은 메시지를 모두 기록한다.
// 테스트 JVM에 하나만 뜬다. 처음 쓸 때 읽기 시작하고, group이 처음이라 topic의 처음부터 읽는다.
object FakeStudio {
    class Received(val topic: String, val key: String?, val headers: Map<String, String>, val body: String)

    val received = CopyOnWriteArrayList<Received>()

    // true면 판정 결과의 발행이 실패한다(TestOutboxSender). broker에 닿지 못하는 상황이다.
    @Volatile
    var failPublish: Boolean = false

    // 읽은 메시지의 event-id(outbox 행 id).
    private val consumed = ConcurrentHashMap.newKeySet<String>()

    init {
        Thread(::consume, "fake-studio-consumer").apply { isDaemon = true }.start()
    }

    fun reset() {
        failPublish = false
        received.clear()
    }

    // 그 심사 id가 key인 판정 결과들.
    fun receivedFor(reviewRequestId: String): List<Received> =
        received.filter { it.topic == "review.review-decided" && it.key == reviewRequestId }

    // 그 심사 요청 id가 key인 거절들.
    fun rejectionsFor(reviewRequestId: String): List<Received> =
        received.filter { it.topic == "review.review-request-rejected" && it.key == reviewRequestId }

    // 그 심사 요청 id의 거절이 올 때까지 기다린다(10초까지). 거절은 consumer가 요청을 읽은 뒤 따로 발행된다.
    fun awaitRejection(reviewRequestId: String): Received? {
        val deadline = System.nanoTime() + 10_000_000_000
        while (rejectionsFor(reviewRequestId).isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        return rejectionsFor(reviewRequestId).firstOrNull()
    }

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
            ConsumerConfig.GROUP_ID_CONFIG to "fake-studio",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
        )
        KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
            consumer.subscribe(listOf("review.review-decided", "review.review-request-rejected"))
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
