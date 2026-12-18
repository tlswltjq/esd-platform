package com.esd.order.api

import com.esd.order.PostgresTestConfiguration
import com.esd.order.api.OrderClient.Companion.assertProblem
import com.esd.order.api.OrderClient.Companion.field
import com.esd.order.api.OrderClient.Companion.memberToken
import java.net.http.HttpResponse
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 주문 목록과 상세. 테스트마다 새 구매자를 써서 다른 테스트의 주문과 섞이지 않게 한다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderQueryApiTest(
    @param:LocalServerPort private val port: Int,
) {
    private val order = OrderClient(port)

    @BeforeEach
    fun resetFakes() = FakeCatalog.reset()

    @Test
    @DisplayName("목록은 내 주문만 최근 순으로 답한다. items, page, size, total이 있다")
    fun listsMyOrdersNewestFirst() {
        val buyer = memberToken(newBuyer())
        val other = memberToken(newBuyer())
        val ids = (1..3).map { create("query-list-$it", buyer) }
        create("query-list-1", other)

        val response = order.get("/orders", buyer)

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(ids.reversed(), ids(response))
        assertTrue(response.body().contains("\"page\":0,\"size\":20,\"total\":3"), response.body())
        assertTrue(response.body().contains("\"productCode\":\"query-list-3\""), response.body())
        assertTrue(!response.body().contains("usr_"), response.body())
    }

    @Test
    @DisplayName("목록은 page와 size로 나눠 읽는다. 범위를 넘은 page는 빈 items다")
    fun pagesOrders() {
        val buyer = memberToken(newBuyer())
        val ids = (1..5).map { create("query-page-$it", buyer) }.reversed()

        val first = order.get("/orders?page=0&size=2", buyer)
        val third = order.get("/orders?page=2&size=2", buyer)
        val beyond = order.get("/orders?page=3&size=2", buyer)

        assertEquals(ids.subList(0, 2), ids(first))
        assertTrue(first.body().contains("\"page\":0,\"size\":2,\"total\":5"), first.body())
        assertEquals(ids.subList(4, 5), ids(third))
        assertEquals(emptyList<String>(), ids(beyond))
        assertTrue(beyond.body().contains("\"page\":3,\"size\":2,\"total\":5"), beyond.body())
    }

    @Test
    @DisplayName("주문이 없는 구매자의 목록은 빈 items와 total 0이다")
    fun listsNothingForNewBuyer() {
        val response = order.get("/orders", memberToken(newBuyer()))

        assertEquals(200, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"items\":[]"), response.body())
        assertTrue(response.body().contains("\"total\":0"), response.body())
    }

    @Test
    @DisplayName("page나 size가 범위 밖이면 400 ORDER-009이고, 숫자가 아니면 400 ORDER-900이다")
    fun rejectsInvalidPage() {
        for (query in listOf("page=-1", "page=10001", "size=0", "size=101")) {
            assertProblem(order.get("/orders?$query"), 400, "ORDER-009")
        }
        assertProblem(order.get("/orders?page=abc"), 400, "ORDER-900")
        assertEquals(200, order.get("/orders?page=10000&size=100").statusCode())
    }

    @Test
    @DisplayName("상세는 주문 생성의 응답과 같은 본문을 답한다")
    fun getsMyOrder() {
        val buyer = memberToken(newBuyer())
        FakeCatalog.put(FakeCatalog.Product("query-get-1", contentVersion = 3, title = "내 게임", price = 12000))
        val created = order.createOrder("query-get-1", token = buyer)

        val response = order.get("/orders/${field(created, "id")}", buyer)

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(created.body(), response.body())
    }

    @Test
    @DisplayName("없는 주문, 남의 주문, 형식이 틀린 id는 모두 404 ORDER-010이다")
    fun hidesOtherOrders() {
        val id = create("query-get-2", memberToken(newBuyer()))

        assertProblem(order.get("/orders/$id", memberToken(newBuyer())), 404, "ORDER-010")
        assertProblem(order.get("/orders/ord_" + "0".repeat(32)), 404, "ORDER-010")
        assertProblem(order.get("/orders/not-an-id"), 404, "ORDER-010")
        assertProblem(order.get("/orders/${id.uppercase()}"), 404, "ORDER-010")
    }

    @Test
    @DisplayName("조회도 내부 토큰이 없으면 401, 구매자(MEMBER)가 아니면 403이다")
    fun rejectsOthers() {
        val id = create("query-get-3", memberToken(newBuyer()))

        for (path in listOf("/orders", "/orders/$id")) {
            assertProblem(order.get(path, token = null), 401, "ORDER-001")
            assertProblem(order.get(path, token = InternalTokens.sign(accountType = "CREATOR")), 403, "ORDER-002")
            assertProblem(order.get(path, token = InternalTokens.sign(accountType = "REVIEWER")), 403, "ORDER-002")
            assertProblem(order.get(path, token = InternalTokens.signService()), 403, "ORDER-002")
        }
    }

    @Test
    @DisplayName("조회는 catalog를 호출하지 않는다")
    fun doesNotCallCatalog() {
        val buyer = memberToken(newBuyer())
        val id = create("query-get-4", buyer)
        FakeCatalog.reset()

        order.get("/orders", buyer)
        order.get("/orders/$id", buyer)

        assertTrue(FakeCatalog.received.isEmpty())
    }

    private fun newBuyer(): String = "usr_" + UUID.randomUUID().toString().replace("-", "")

    // 주문을 만들고 id를 돌려준다.
    private fun create(productCode: String, token: String): String {
        FakeCatalog.put(FakeCatalog.Product(productCode))
        val response = order.createOrder(productCode, token = token)
        assertEquals(201, response.statusCode(), response.body())
        return field(response, "id")
    }

    private fun ids(response: HttpResponse<String>): List<String> =
        Regex(""""id":"(ord_[0-9a-f]{32})"""").findAll(response.body()).map { it.groupValues[1] }.toList()
}
