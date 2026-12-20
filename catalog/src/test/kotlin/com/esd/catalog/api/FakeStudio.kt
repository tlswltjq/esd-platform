package com.esd.catalog.api

import com.esd.catalog.TestKafka
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer

// studio 서비스 자리에 세우는 가짜다. catalog가 발행하는 topic 둘(catalog.release-completed, catalog.release-rejected)을 읽어
// 받은 메시지를 모두 기록한다.
// 테스트 JVM에 하나만 뜬다. 처음 쓸 때 읽기 시작하고, group이 처음이라 topic의 처음부터 읽는다.
object FakeStudio {
    class Received(val topic: String, val key: String?, val headers: Map<String, String>, val body: String)

    val received = CopyOnWriteArrayList<Received>()

    // true면 결과의 발행이 실패한다(TestOutboxSender). broker에 닿지 못하는 상황이다.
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

    // 그 출시 요청 id가 key인 결과들(완료와 거절).
    fun receivedFor(releaseRequestId: String): List<Received> = received.filter { it.key == releaseRequestId }

    // 그 출시 요청 id의 결과가 올 때까지 기다린다(10초까지). 결과는 consumer가 요청을 처리한 뒤 따로 발행된다.
    fun awaitResult(releaseRequestId: String): Received? {
        val deadline = System.nanoTime() + 10_000_000_000
        while (receivedFor(releaseRequestId).isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        return receivedFor(releaseRequestId).firstOrNull()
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
            consumer.subscribe(listOf("catalog.release-completed", "catalog.release-rejected"))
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
