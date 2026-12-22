package com.esd.license.api

import com.esd.license.MySqlTestConfiguration
import com.esd.license.api.LicenseClient.Companion.assertProblem
import com.esd.license.api.LicenseClient.Companion.field
import com.esd.license.api.LicenseClient.Companion.memberToken
import java.net.http.HttpResponse
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CyclicBarrier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient

// 보관함 조회와 등록. 구매분은 테스트가 table에 직접 넣는다(결제 완료를 받아 넣는 것은 OrderPaidConsumerTest가 본다).
// 테스트마다 새 구매자를 써서 다른 테스트의 구매분과 섞이지 않게 한다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StorageApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    private val license = LicenseClient(port)

    @Test
    @DisplayName("보관함은 내 STORED 구매분만 최근 순으로 답한다. items, page, size, total이 있다")
    fun listsMyStoredPurchasesNewestFirst() {
        val buyerId = newBuyerId()
        val ids = (1..3).map { insert(buyerId, "list-$it", secondsAgo = 10L - it) }
        insert(buyerId, "list-registered", status = "REGISTERED")
        insert(newBuyerId(), "list-1")

        val response = license.get("/storage", memberToken(buyerId))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(ids.reversed(), ids(response))
        assertTrue(response.body().contains("\"page\":0,\"size\":20,\"total\":3"), response.body())
        assertTrue(response.body().contains("\"productCode\":\"list-3\",\"title\":\"list-3 제목\",\"contentVersion\":2,\"orderId\":\"ord_"), response.body())
        assertTrue(Regex(""""acquiredAt":"[0-9T:.-]+Z","registrable":true""").containsMatchIn(response.body()), response.body())
        assertTrue(!response.body().contains("usr_"), response.body())
    }

    @Test
    @DisplayName("같은 게임을 이미 등록했으면 그 게임의 구매분은 registrable이 false다")
    fun marksOwnedGamesNotRegistrable() {
        val buyerId = newBuyerId()
        insert(buyerId, "owned-game", status = "REGISTERED")
        val again = insert(buyerId, "owned-game", secondsAgo = 2)
        val other = insert(buyerId, "other-game", secondsAgo = 1)
        // 남이 등록한 것은 나와 무관하다.
        insert(newBuyerId(), "other-game", status = "REGISTERED")

        val response = license.get("/storage", memberToken(buyerId))

        assertEquals(listOf(other, again), ids(response))
        assertEquals(listOf("true", "false"), Regex(""""registrable":(true|false)""").findAll(response.body()).map { it.groupValues[1] }.toList())
    }

    @Test
    @DisplayName("보관함은 page와 size로 나눠 읽는다. 범위를 넘은 page와 구매분이 없는 구매자는 빈 items다")
    fun pagesStorage() {
        val buyerId = newBuyerId()
        val ids = (1..5).map { insert(buyerId, "page-$it", secondsAgo = 10L - it) }.reversed()
        val token = memberToken(buyerId)

        val first = license.get("/storage?page=0&size=2", token)
        val third = license.get("/storage?page=2&size=2", token)
        val beyond = license.get("/storage?page=3&size=2", token)
        val nobody = license.get("/storage", memberToken(newBuyerId()))

        assertEquals(ids.subList(0, 2), ids(first))
        assertTrue(first.body().contains("\"page\":0,\"size\":2,\"total\":5"), first.body())
        assertEquals(ids.subList(4, 5), ids(third))
        assertEquals(emptyList<String>(), ids(beyond))
        assertTrue(beyond.body().contains("\"page\":3,\"size\":2,\"total\":5"), beyond.body())
        assertTrue(nobody.body().contains("\"items\":[]") && nobody.body().contains("\"total\":0"), nobody.body())
    }

    @Test
    @DisplayName("page나 size가 범위 밖이면 400 LICENSE-003이고, 숫자가 아니면 400 LICENSE-900이다")
    fun rejectsInvalidPage() {
        for (query in listOf("page=-1", "page=10001", "size=0", "size=101")) {
            assertProblem(license.get("/storage?$query"), 400, "LICENSE-003")
        }
        assertProblem(license.get("/storage?page=abc"), 400, "LICENSE-900")
        assertEquals(200, license.get("/storage?page=10000&size=100").statusCode())
    }

    @Test
    @DisplayName("등록하면 구매분이 REGISTERED가 되고 등록 시각이 생긴다. 보관함에서 빠진다")
    fun registersPurchase() {
        val buyerId = newBuyerId()
        val token = memberToken(buyerId)
        val id = insert(buyerId, "register-game")
        val before = Instant.now().minusSeconds(1)

        val response = license.post("/storage/$id/registration", token = token)

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(id, field(response, "id"))
        assertEquals("register-game", field(response, "productCode"))
        assertEquals("REGISTERED", field(response, "status"))
        val registeredAt = Instant.parse(field(response, "registeredAt"))
        assertTrue(!registeredAt.isBefore(before) && !registeredAt.isAfter(Instant.now().plusSeconds(1)), "registeredAt=$registeredAt")
        assertTrue(!response.body().contains("usr_"), response.body())
        val row = row(id)
        assertEquals("REGISTERED", row["status"])
        assertEquals(registeredAt, (row["registered_at"] as LocalDateTime).toInstant(ZoneOffset.UTC))
        assertEquals(emptyList<String>(), ids(license.get("/storage", token)))
    }

    @Test
    @DisplayName("이미 등록한 구매분을 다시 등록하면 같은 본문을 답한다. 등록 시각은 바뀌지 않는다")
    fun repeatsRegistration() {
        val buyerId = newBuyerId()
        val id = insert(buyerId, "repeat-game")

        val first = license.post("/storage/$id/registration", token = memberToken(buyerId))
        val second = license.post("/storage/$id/registration", token = memberToken(buyerId))

        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
    }

    @Test
    @DisplayName("같은 게임을 이미 등록했으면 409 LICENSE-005이고 구매분은 보관함에 남는다. 다른 게임은 등록된다")
    fun rejectsOwnedGame() {
        val buyerId = newBuyerId()
        val token = memberToken(buyerId)
        val first = insert(buyerId, "twice-game", secondsAgo = 2)
        val second = insert(buyerId, "twice-game", secondsAgo = 1)
        val other = insert(buyerId, "another-game")
        license.post("/storage/$first/registration", token = token)

        assertProblem(license.post("/storage/$second/registration", token = token), 409, "LICENSE-005")

        assertEquals("STORED", row(second)["status"])
        assertNull(row(second)["registered_at"])
        assertEquals(200, license.post("/storage/$other/registration", token = token).statusCode())
        assertEquals(listOf(second), ids(license.get("/storage", token)))
    }

    @Test
    @DisplayName("남이 같은 게임을 등록한 것은 내 등록을 막지 않는다")
    fun doesNotMixBuyers() {
        val mine = newBuyerId()
        val id = insert(mine, "shared-game")
        insert(newBuyerId(), "shared-game", status = "REGISTERED")

        assertEquals(200, license.post("/storage/$id/registration", token = memberToken(mine)).statusCode())
    }

    @Test
    @DisplayName("없는 구매분, 남의 구매분, 형식이 틀린 id는 모두 404 LICENSE-004다. 남의 구매분은 바뀌지 않는다")
    fun hidesOtherPurchases() {
        val id = insert(newBuyerId(), "hidden-game")
        val token = memberToken(newBuyerId())

        assertProblem(license.post("/storage/$id/registration", token = token), 404, "LICENSE-004")
        assertProblem(license.post("/storage/lic_" + "0".repeat(32) + "/registration", token = token), 404, "LICENSE-004")
        assertProblem(license.post("/storage/not-an-id/registration", token = token), 404, "LICENSE-004")
        assertProblem(license.post("/storage/${id.uppercase()}/registration", token = token), 404, "LICENSE-004")
        assertEquals("STORED", row(id)["status"])
    }

    @Test
    @DisplayName("같은 게임의 구매분 둘을 동시에 등록하면 하나만 등록되고 다른 하나는 409 LICENSE-005다")
    fun registersOnlyOneOfSameGameAtOnce() {
        repeat(5) { round ->
            val buyerId = newBuyerId()
            val token = memberToken(buyerId)
            val ids = listOf(insert(buyerId, "race-game-$round"), insert(buyerId, "race-game-$round"))

            val responses = together(ids.map { id -> { license.post("/storage/$id/registration", token = token) } })

            assertEquals(listOf(200, 409), responses.map { it.statusCode() }.sorted(), responses.map { it.body() }.toString())
            assertProblem(responses.single { it.statusCode() == 409 }, 409, "LICENSE-005")
            assertEquals(listOf("REGISTERED", "STORED"), ids.map { row(it)["status"] as String }.sorted())
        }
    }

    @Test
    @DisplayName("같은 구매분의 등록을 동시에 요청하면 둘 다 같은 본문을 받는다")
    fun registersSamePurchaseOnceAtOnce() {
        val buyerId = newBuyerId()
        val token = memberToken(buyerId)
        val id = insert(buyerId, "same-race-game")

        val responses = together(List(2) { { license.post("/storage/$id/registration", token = token) } })

        assertEquals(listOf(200, 200), responses.map { it.statusCode() }, responses.map { it.body() }.toString())
        assertEquals(responses[0].body(), responses[1].body())
    }

    @Test
    @DisplayName("보관함은 내부 토큰이 없으면 401, 구매자(MEMBER)가 아니면 403이다")
    fun rejectsOthers() {
        val id = insert(newBuyerId(), "guarded-game")

        assertProblem(license.get("/storage", token = null), 401, "LICENSE-001")
        assertProblem(license.post("/storage/$id/registration", token = null), 401, "LICENSE-001")
        for (token in listOf(InternalTokens.sign(accountType = "CREATOR"), InternalTokens.sign(accountType = "REVIEWER"), InternalTokens.signService())) {
            assertProblem(license.get("/storage", token = token), 403, "LICENSE-002")
            assertProblem(license.post("/storage/$id/registration", token = token), 403, "LICENSE-002")
        }
        assertEquals("STORED", row(id)["status"])
    }

    private fun newBuyerId(): String = "usr_" + UUID.randomUUID().toString().replace("-", "")

    private fun newId(prefix: String): String = prefix + UUID.randomUUID().toString().replace("-", "")

    // 구매분 하나를 넣고 id를 돌려준다. 저장한 시각은 지금에서 secondsAgo초 전이다.
    private fun insert(buyerId: String, productCode: String, status: String = "STORED", secondsAgo: Long = 0): String {
        val id = newId("lic_")
        jdbcClient.sql(
            """
            insert into license (id, buyer_id, product_code, title, content_version, order_id, status, acquired_at, registered_at)
            values (:id, :buyerId, :productCode, :title, 2, :orderId, :status,
                    utc_timestamp(6) - interval :secondsAgo second, if(:status = 'REGISTERED', utc_timestamp(6), null))
            """.trimIndent(),
        )
            .param("id", id)
            .param("buyerId", buyerId)
            .param("productCode", productCode)
            .param("title", "$productCode 제목")
            .param("orderId", newId("ord_"))
            .param("status", status)
            .param("secondsAgo", secondsAgo)
            .update()
        return id
    }

    private fun row(id: String): Map<String, Any?> =
        jdbcClient.sql("select * from license where id = :id").param("id", id).query().singleRow()

    // 목록 응답의 구매분 id를 순서대로 꺼낸다.
    private fun ids(response: HttpResponse<String>): List<String> =
        Regex(""""id":"(lic_[0-9a-f]{32})"""").findAll(response.body()).map { it.groupValues[1] }.toList()

    // 요청들을 같은 순간에 보낸다.
    private fun together(calls: List<() -> HttpResponse<String>>): List<HttpResponse<String>> {
        val barrier = CyclicBarrier(calls.size)
        return calls.map { call ->
            CompletableFuture.supplyAsync {
                barrier.await()
                call()
            }
        }.map { it.get() }
    }
}
