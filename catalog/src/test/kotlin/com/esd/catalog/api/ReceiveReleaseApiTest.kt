package com.esd.catalog.api

import com.esd.catalog.MySqlTestConfiguration
import com.esd.catalog.TestKafka
import com.esd.catalog.api.Releases.body
import com.esd.catalog.api.Releases.newCode
import com.esd.catalog.api.Releases.newId
import com.esd.catalog.storage.ProductJpaRepository
import com.esd.catalog.storage.ProductReleaseJpaRepository
import com.esd.outbox.OutboxRelay
import com.esd.outbox.OutboxStore
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

// 서버를 띄우고, studio 대신 테스트가 출시 요청을 Kafka topic studio.release-requested에 발행한다.
// 결과를 읽는 studio 자리에는 가짜 consumer(FakeStudio)를 세운다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReceiveReleaseApiTest(
    @param:Autowired private val productReleaseJpaRepository: ProductReleaseJpaRepository,
    @param:Autowired private val productJpaRepository: ProductJpaRepository,
    @param:Autowired private val outboxStore: OutboxStore,
    @param:Autowired private val outboxRelay: OutboxRelay,
) {
    @BeforeEach
    fun resetFake() {
        FakeStudio.reset()
    }

    @Test
    @DisplayName("처음 출시하면 상품을 만들고 완료를 topic catalog.release-completed에 발행한다. key는 출시 요청 id고 releasedAt은 저장한 시각이다")
    fun createsProduct() {
        val id = newId("rel")
        val code = newCode()
        val projectId = newId("prj")

        Releases.publish(body(id, code, projectId, title = "첫 게임"))

        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(projectId, product.projectId)
        assertEquals(3, product.contentVersion)
        assertEquals("첫 게임", product.title)
        assertEquals(product.firstReleasedAt, product.releasedAt)
        // 스냅샷은 받은 내용 그대로 남는다.
        assertTrue(product.snapshot.contains("\"genres\":[\"ACTION\",\"PUZZLE\"]"), product.snapshot)
        assertTrue(product.snapshot.contains("\"videoUrl\":null"), product.snapshot)
        val release = productReleaseJpaRepository.findById(id).orElseThrow()
        assertEquals(code, release.productCode)

        val completed = FakeStudio.awaitResult(id) ?: fail("완료가 발행되지 않았다")
        assertEquals("catalog.release-completed", completed.topic)
        assertEquals(id, completed.key)
        assertEquals("RELEASE_COMPLETED", completed.headers["event-type"])
        val releasedAt = Regex("""^\{"releaseRequestId":"$id","releasedAt":"([^"]+)"}$""").find(completed.body)?.groupValues?.get(1)
            ?: fail("본문: ${completed.body}")
        assertEquals(release.releasedAt, Instant.parse(releasedAt).truncatedTo(ChronoUnit.MICROS))
        val row = outboxStore.findByKey(id).single()
        assertEquals("RELEASE_COMPLETED", row.type)
        assertEquals(completed.body, row.payload)
        assertEquals(row.id, completed.headers["event-id"])
    }

    @Test
    @DisplayName("같은 프로젝트의 더 높은 버전을 출시하면 상품 내용을 교체하고 첫 출시 시각은 유지한다")
    fun replacesWithNewerVersion() {
        val code = newCode()
        val projectId = newId("prj")
        Releases.publish(body(newId("rel"), code, projectId, contentVersion = 3, title = "처음 제목"))
        val first = productJpaRepository.findById(code).orElseThrow()
        val id = newId("rel")

        Releases.publish(body(id, code, projectId, contentVersion = 5, title = "바뀐 제목"))

        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(5, product.contentVersion)
        assertEquals("바뀐 제목", product.title)
        assertEquals(first.firstReleasedAt, product.firstReleasedAt)
        assertFalse(product.releasedAt.isBefore(first.releasedAt))
        assertEquals("catalog.release-completed", FakeStudio.awaitResult(id)?.topic)
    }

    @Test
    @DisplayName("늦게 도착한 낮은 버전의 출시는 이력을 남기고 완료를 발행하지만 상품은 그대로 둔다")
    fun keepsProductForOlderVersion() {
        val code = newCode()
        val projectId = newId("prj")
        Releases.publish(body(newId("rel"), code, projectId, contentVersion = 5, title = "새 제목"))
        val olderId = newId("rel")

        Releases.publish(body(olderId, code, projectId, contentVersion = 3, title = "옛 제목"))

        assertTrue(productReleaseJpaRepository.existsById(olderId))
        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(5, product.contentVersion)
        assertEquals("새 제목", product.title)
        assertEquals("catalog.release-completed", FakeStudio.awaitResult(olderId)?.topic)
    }

    @Test
    @DisplayName("같은 출시 요청을 다시 받으면 상품을 건드리지 않고 완료도 다시 발행하지 않는다. 틀린 값으로 다시 와도 거절하지 않는다")
    fun receivingAgainKeepsTheFirst() {
        val id = newId("rel")
        val code = newCode()
        val projectId = newId("prj")
        Releases.publish(body(id, code, projectId, title = "처음 제목"))
        assertNotNull(FakeStudio.awaitResult(id))

        Releases.publish(body(id, code, projectId, contentVersion = 9, title = "바뀐 제목"))
        repeat(6) { Releases.publish(body(id, code, projectId)) }
        Releases.publish(body(id, code, projectId, title = ""))

        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(3, product.contentVersion)
        assertEquals("처음 제목", product.title)
        assertEquals(1, productReleaseJpaRepository.findAll().count { it.releaseId == id })
        assertEquals(listOf("RELEASE_COMPLETED"), outboxStore.findByKey(id).map { it.type })
        assertEquals(1, FakeStudio.receivedFor(id).size)
    }

    @Test
    @DisplayName("다른 프로젝트가 출시한 상품 코드면 거절을 topic catalog.release-rejected에 발행하고 출시 이력도 상품도 건드리지 않는다")
    fun rejectsProductCodeOfAnotherProject() {
        val code = newCode()
        val ownerProject = newId("prj")
        Releases.publish(body(newId("rel"), code, ownerProject, title = "주인의 게임"))
        val id = newId("rel")

        Releases.publish(body(id, code, newId("prj"), contentVersion = 9, title = "남의 게임"))

        assertFalse(productReleaseJpaRepository.existsById(id))
        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(ownerProject, product.projectId)
        assertEquals("주인의 게임", product.title)
        val rejection = FakeStudio.awaitResult(id) ?: fail("거절이 발행되지 않았다")
        assertEquals("catalog.release-rejected", rejection.topic)
        assertEquals(id, rejection.key)
        assertEquals("RELEASE_REJECTED", rejection.headers["event-type"])
        assertTrue(
            Regex("""^\{"releaseRequestId":"$id","rejectedAt":"[^"]+","reason":"PRODUCT_CODE_TAKEN"}$""").matches(rejection.body),
            rejection.body,
        )
    }

    @Test
    @DisplayName("값이 틀리거나 필드가 빠진 요청은 저장하지 않고 거절을 발행한다. 이유는 INVALID_RELEASE다")
    fun rejectsInvalidRequests() {
        val cases = listOf(
            "프로젝트 id" to { id: String -> body(id, projectId = "project-1") },
            "소유자 id" to { id: String -> body(id, ownerId = "someone") },
            "버전" to { id: String -> body(id, contentVersion = 0) },
            "빈 상품 코드" to { id: String -> body(id, productCode = "") },
            "빈 제목" to { id: String -> body(id, title = "") },
            "스냅샷 없음" to { id: String -> """{"releaseRequestId":"$id"}""" },
            "빠진 필드" to { id: String -> body(id).replace("\"buildChecksum\": \"${"a".repeat(64)}\"", "\"buildChecksum\": null") },
            // snapshot 안의 type이 틀려도 출시 요청 id는 읽을 수 있어 거절한다(#466).
            "type이 틀린 필드" to { id: String -> body(id).replace("\"contentVersion\": 3", "\"contentVersion\": \"셋\"") },
            "객체가 온 필드" to { id: String -> body(id).replace("\"contentVersion\": 3", "\"contentVersion\": {}") },
            "객체가 아닌 스냅샷" to { id: String -> """{"releaseRequestId":"$id","snapshot":"없음"}""" },
            // 변환할 수 있는 값이어도 type이 다르면 거절한다. 숫자 자리의 숫자 문자열, 문자열 자리의 숫자다.
            "숫자 문자열" to { id: String -> body(id).replace("\"contentVersion\": 3", "\"contentVersion\": \"3\"") },
            "소수" to { id: String -> body(id).replace("\"contentVersion\": 3", "\"contentVersion\": 3.0") },
            "문자열 자리의 숫자" to { id: String -> body(id).replace("\"currency\": \"KRW\"", "\"currency\": 1") },
            "문자열이 아닌 장르" to { id: String -> body(id).replace("\"genres\": [", "\"genres\": [1, ") },
        )
        cases.forEach { (case, make) ->
            val id = newId("rel")

            Releases.publish(make(id))

            assertFalse(productReleaseJpaRepository.existsById(id), case)
            val rejection = FakeStudio.awaitResult(id) ?: fail("$case: 거절이 발행되지 않았다")
            assertEquals("catalog.release-rejected", rejection.topic, case)
            assertTrue(rejection.body.contains("\"reason\":\"INVALID_RELEASE\""), "$case: ${rejection.body}")
        }
    }

    @Test
    @DisplayName("읽을 수 없는 메시지와 출시 요청 id를 알 수 없는 요청은 넘긴다. 거절을 발행하지 않고 뒤에 온 요청은 그대로 처리한다")
    fun skipsUnreadableMessages() {
        val before = FakeStudio.received.size
        val wrongType = newId("rel")

        listOf(
            "{",
            "not-json",
            "{}",
            body("rel_1"),
            body(newId("rvw")),
            // 출시 요청 id의 type이 틀리면 변환에 실패해서 거절하지 못한다.
            body(wrongType).replace("\"releaseRequestId\": \"$wrongType\"", "\"releaseRequestId\": {\"id\": \"$wrongType\"}"),
        ).forEach { Releases.publish(it) }
        val id = newId("rel")
        Releases.publish(body(id))

        assertEquals("catalog.release-completed", FakeStudio.awaitResult(id)?.topic)
        assertEquals(1, FakeStudio.received.size - before)
        assertTrue(outboxStore.findByKey(wrongType).isEmpty())
        assertFalse(productReleaseJpaRepository.existsById(wrongType))
        // 변환하지 못해 넘긴 메시지는 dead letter topic에 본문 그대로 남는다.
        val dead = TestKafka.read("studio.release-requested.dlt")
        assertTrue(dead.any { it.value() == "not-json" }, dead.map { it.value() }.toString())
        assertTrue(dead.any { it.value().contains(wrongType) })
        assertTrue(dead.all { String(it.headers().lastHeader("kafka_dlt-original-topic").value()) == "studio.release-requested" })
    }

    @Test
    @DisplayName("broker에 닿지 못해 결과를 발행하지 못해도 상품과 출시 이력은 저장된다. 결과는 outbox에 남고 relay가 발행한다")
    fun relayPublishesAfterFailure() {
        val id = newId("rel")
        val code = newCode()
        FakeStudio.failPublish = true

        Releases.publish(body(id, code))

        assertTrue(productJpaRepository.existsById(code))
        assertTrue(productReleaseJpaRepository.existsById(id))
        val pending = awaitAttempted(id)
        assertNull(pending.publishedAt)
        assertTrue(FakeStudio.receivedFor(id).isEmpty())

        FakeStudio.failPublish = false
        val wait = pending.nextAttemptAt.toEpochMilli() - System.currentTimeMillis() + 50
        if (wait > 0) Thread.sleep(wait)
        outboxRelay.run()

        assertEquals(1, FakeStudio.receivedFor(id).size)
        val row = outboxStore.findByKey(id).single()
        assertEquals(2, row.attempts)
        assertNotNull(row.publishedAt)
    }

    // commit 직후의 즉시 발행은 다른 thread에서 한다. 한 번 시도할 때까지 기다린다(10초까지).
    private fun awaitAttempted(key: String) = run {
        val deadline = System.nanoTime() + 10_000_000_000
        while (outboxStore.findByKey(key).none { it.attempts > 0 } && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        outboxStore.findByKey(key).single()
    }
}
