package com.esd.studio.api

import com.esd.studio.TestKafka
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer

// catalog 서비스 자리에 세우는 가짜다. Kafka topic studio.release-requested를 읽어 받은 메시지를 모두 기록하고,
// 실제 catalog처럼 결과 이벤트를 발행한다. 무엇을 발행할지는 answer로 정한다.
// 테스트 JVM에 하나만 뜬다. 처음 쓸 때 읽기 시작하고, group이 처음이라 topic의 처음부터 읽는다.
object FakeCatalog {
    class Received(val topic: String, val key: String?, val headers: Map<String, String>, val body: String)

    enum class Answer {
        // 출시 완료(catalog.release-completed)를 발행한다.
        COMPLETE,

        // 거절(catalog.release-rejected)을 발행한다.
        REJECT,

        // 아무것도 발행하지 않는다. 테스트가 결과를 직접 발행한다.
        NONE,
    }

    // 완료 이벤트에 싣는 releasedAt. 실제 catalog는 출시를 저장한 시각을 싣는다.
    const val RELEASED_AT = "2026-12-17T03:04:05.123456Z"

    val received = CopyOnWriteArrayList<Received>()

    @Volatile
    var answer: Answer = Answer.COMPLETE

    // true면 출시 요청의 발행이 실패한다(TestOutboxSender). broker에 닿지 못하는 상황이다.
    @Volatile
    var failPublish: Boolean = false

    // 읽고 결과까지 발행한 메시지의 event-id(outbox 행 id).
    private val consumed = ConcurrentHashMap.newKeySet<String>()

    init {
        Thread(::consume, "fake-catalog-consumer").apply { isDaemon = true }.start()
    }

    fun reset() {
        answer = Answer.COMPLETE
        failPublish = false
        received.clear()
    }

    // 본문에 그 값(프로젝트 id, 출시 요청 id)이 든 메시지들.
    fun receivedFor(value: String): List<Received> = received.filter { it.body.contains("\"$value\"") }

    // 그 event-id의 메시지를 읽고 결과를 발행하고, studio가 그 결과를 읽을 때까지 기다린다(10초까지).
    fun awaitAnswered(eventId: String) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (eventId !in consumed && System.nanoTime() < deadline) {
            Thread.sleep(5)
        }
        TestKafka.awaitConsumed("catalog.release-completed")
        TestKafka.awaitConsumed("catalog.release-rejected")
    }

    private fun consume() {
        val props = mapOf<String, Any>(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to TestKafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "fake-catalog",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
        )
        KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
            consumer.subscribe(listOf("studio.release-requested"))
            while (true) {
                consumer.poll(Duration.ofMillis(100)).forEach { record ->
                    val headers = record.headers().associate { it.key() to String(it.value(), Charsets.UTF_8) }
                    received.add(Received(record.topic(), record.key(), headers, record.value()))
                    answer(record.value())
                    headers["event-id"]?.let { consumed.add(it) }
                }
            }
        }
    }

    // 실제 catalog가 발행하는 본문과 같은 모양이다. key는 출시 요청 id다.
    private fun answer(body: String) {
        val id = Regex(""""releaseRequestId":"([^"]*)"""").find(body)?.groupValues?.get(1) ?: return
        when (answer) {
            Answer.COMPLETE -> TestKafka.publish("catalog.release-completed", id, """{"releaseRequestId":"$id","releasedAt":"$RELEASED_AT"}""")
            Answer.REJECT -> TestKafka.publish(
                "catalog.release-rejected", id, """{"releaseRequestId":"$id","rejectedAt":"$RELEASED_AT","reason":"PRODUCT_CODE_TAKEN"}""",
            )
            Answer.NONE -> {}
        }
    }
}
