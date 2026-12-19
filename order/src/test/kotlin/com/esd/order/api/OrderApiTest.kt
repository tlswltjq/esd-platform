package com.esd.order.api

import com.esd.order.PostgresTestConfiguration
import com.esd.order.api.OrderClient.Companion.BUYER_A
import com.esd.order.api.OrderClient.Companion.BUYER_B
import com.esd.order.api.OrderClient.Companion.assertProblem
import com.esd.order.api.OrderClient.Companion.field
import com.esd.order.api.OrderClient.Companion.memberToken
import com.esd.order.api.OrderClient.Companion.orderBody
import com.esd.order.storage.OrderJpaRepository
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄운다. catalog 자리에는 가짜 서버(FakeCatalog)를 세운다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val orderJpaRepository: OrderJpaRepository,
) {
    private val order = OrderClient(port)

    @BeforeEach
    fun resetFakes() = FakeCatalog.reset()

    @Test
    @DisplayName("주문을 만들면 201이고 catalog의 값으로 PENDING 주문이 저장된다. expiresAt은 생성 30분 뒤다")
    fun createsOrder() {
        FakeCatalog.put(FakeCatalog.Product("order-1", contentVersion = 3, title = "내 게임", price = 12000))
        val requestId = UUID.randomUUID().toString()

        val response = order.createOrder("order-1", requestId = requestId)

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertTrue(Regex("^ord_[0-9a-f]{32}$").matches(id), id)
        assertEquals(requestId, field(response, "requestId"))
        assertEquals("order-1", field(response, "productCode"))
        assertEquals("내 게임", field(response, "title"))
        assertEquals("KRW", field(response, "currency"))
        assertEquals("PENDING", field(response, "status"))
        assertTrue(response.body().contains("\"contentVersion\":3"), response.body())
        assertTrue(response.body().contains("\"amount\":12000"), response.body())
        val createdAt = Instant.parse(field(response, "createdAt"))
        assertEquals(Duration.ofMinutes(30), Duration.between(createdAt, Instant.parse(field(response, "expiresAt"))))

        val saved = orderJpaRepository.findById(id).orElseThrow()
        assertEquals(BUYER_A, saved.buyerId)
        assertEquals(requestId, saved.requestId)
        assertEquals("order-1", saved.productCode)
        assertEquals("내 게임", saved.title)
        assertEquals(3, saved.contentVersion)
        assertEquals(12000, saved.amount)
        assertEquals("KRW", saved.currency)
        assertEquals("PENDING", saved.status)
        assertEquals(createdAt, saved.createdAt)
    }

    @Test
    @DisplayName("응답에 구매자 id를 싣지 않는다")
    fun doesNotExposeBuyer() {
        FakeCatalog.put(FakeCatalog.Product("order-2"))

        val response = order.createOrder("order-2")

        assertEquals(201, response.statusCode(), response.body())
        assertTrue(!response.body().contains("usr_"), response.body())
    }

    @Test
    @DisplayName("catalog 호출의 내부 토큰은 order가 catalog용 키로 서명한 서비스 토큰이다")
    fun signsServiceToken() {
        FakeCatalog.put(FakeCatalog.Product("order-3"))

        order.createOrder("order-3")

        val sent = FakeCatalog.requestsFor("order-3").single()
        assertEquals("GET", sent.method)
        val jwt = SignedJWT.parse(sent.token)
        assertEquals(JWSAlgorithm.HS256, jwt.header.algorithm)
        assertEquals("order-catalog-test-key", jwt.header.keyID)
        assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode("b3JkZXItdG8tY2F0YWxvZy10ZXN0LWtleS0zMi1ieXRlcw=="))))
        assertEquals("order", jwt.jwtClaimsSet.issuer)
        assertEquals(listOf("catalog"), jwt.jwtClaimsSet.audience)
        // 구매자가 아니라 order 자신의 호출이다.
        assertNull(jwt.jwtClaimsSet.subject)
    }

    @Test
    @DisplayName("같은 requestId로 다시 요청하면 200으로 같은 주문을 답하고 catalog를 다시 호출하지 않는다")
    fun replaysSameRequest() {
        FakeCatalog.put(FakeCatalog.Product("order-4"))
        val requestId = UUID.randomUUID().toString()
        val first = order.createOrder("order-4", requestId = requestId)

        // 대소문자만 다른 UUID도 같은 키다.
        val second = order.createOrder("order-4", requestId = requestId.uppercase())

        assertEquals(201, first.statusCode(), first.body())
        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
        assertEquals(1, FakeCatalog.requestsFor("order-4").size)
        assertEquals(1, orderJpaRepository.findAll().count { it.requestId == requestId })
    }

    @Test
    @DisplayName("재요청은 그 사이 상품의 가격이 바뀌었어도 저장된 주문을 답한다")
    fun replaysEvenAfterProductChanged() {
        FakeCatalog.put(FakeCatalog.Product("order-5", contentVersion = 3, price = 12000))
        val requestId = UUID.randomUUID().toString()
        val first = order.createOrder("order-5", requestId = requestId)
        FakeCatalog.put(FakeCatalog.Product("order-5", contentVersion = 4, price = 15000))

        val second = order.createOrder("order-5", requestId = requestId)

        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
    }

    @Test
    @DisplayName("같은 requestId로 다른 내용을 요청하면 409다")
    fun rejectsReusedRequestId() {
        FakeCatalog.put(FakeCatalog.Product("order-6"), FakeCatalog.Product("order-6b"))
        val requestId = UUID.randomUUID().toString()
        assertEquals(201, order.createOrder("order-6", requestId = requestId).statusCode())

        val otherProduct = order.createOrder("order-6b", requestId = requestId)
        val otherVersion = order.createOrder("order-6", requestId = requestId, contentVersion = 4)
        val otherAmount = order.createOrder("order-6", requestId = requestId, amount = 9000)

        assertProblem(otherProduct, 409, "ORDER-007")
        assertProblem(otherVersion, 409, "ORDER-007")
        assertProblem(otherAmount, 409, "ORDER-007")
        assertEquals(1, orderJpaRepository.findAll().count { it.requestId == requestId })
    }

    @Test
    @DisplayName("멱등 키는 구매자마다 따로다. 다른 구매자는 같은 requestId로 자기 주문을 만든다")
    fun scopesRequestIdToBuyer() {
        FakeCatalog.put(FakeCatalog.Product("order-7"))
        val requestId = UUID.randomUUID().toString()

        val a = order.createOrder("order-7", requestId = requestId, token = memberToken(BUYER_A))
        val b = order.createOrder("order-7", requestId = requestId, token = memberToken(BUYER_B))

        assertEquals(201, a.statusCode(), a.body())
        assertEquals(201, b.statusCode(), b.body())
        assertTrue(field(a, "id") != field(b, "id"))
    }

    @Test
    @DisplayName("같은 상품을 다른 requestId로 주문하면 주문이 하나 더 생긴다")
    fun allowsSeveralOrdersForSameProduct() {
        FakeCatalog.put(FakeCatalog.Product("order-8"))

        val first = order.createOrder("order-8")
        val second = order.createOrder("order-8")

        assertEquals(201, first.statusCode(), first.body())
        assertEquals(201, second.statusCode(), second.body())
        assertTrue(field(first, "id") != field(second, "id"))
    }

    @Test
    @DisplayName("같은 requestId의 요청이 동시에 와도 주문은 하나다. 모두 같은 주문을 답한다")
    fun createsOneOrderForConcurrentRequests() {
        FakeCatalog.put(FakeCatalog.Product("order-9"))
        // 모든 요청이 기존 주문 확인을 지난 뒤에 저장하도록 catalog 응답을 늦춘다.
        FakeCatalog.delayMillis = 300
        val requestId = UUID.randomUUID().toString()
        val executor = Executors.newFixedThreadPool(6)

        val responses: List<HttpResponse<String>> = try {
            executor.invokeAll(List(6) { Callable { order.createOrder("order-9", requestId = requestId) } }).map { it.get() }
        } finally {
            executor.shutdown()
        }

        assertEquals(1, responses.count { it.statusCode() == 201 }, responses.map { it.statusCode() }.toString())
        assertEquals(5, responses.count { it.statusCode() == 200 }, responses.map { it.statusCode() }.toString())
        assertEquals(1, responses.map { field(it, "id") }.distinct().size)
        assertEquals(1, orderJpaRepository.findAll().count { it.requestId == requestId })
    }

    @Test
    @DisplayName("catalog에 없는 상품은 404다")
    fun rejectsUnknownProduct() {
        val response = order.createOrder("no-such-product")

        assertProblem(response, 404, "ORDER-004")
    }

    @Test
    @DisplayName("요청의 버전이나 가격이 catalog의 값과 다르면 409이고 주문은 저장되지 않는다")
    fun rejectsChangedProduct() {
        FakeCatalog.put(FakeCatalog.Product("order-10", contentVersion = 4, price = 15000))
        val staleVersion = UUID.randomUUID().toString()
        val staleAmount = UUID.randomUUID().toString()

        assertProblem(order.createOrder("order-10", requestId = staleVersion, contentVersion = 3, amount = 15000), 409, "ORDER-005")
        assertProblem(order.createOrder("order-10", requestId = staleAmount, contentVersion = 4, amount = 12000), 409, "ORDER-005")

        assertEquals(0, orderJpaRepository.findAll().count { it.requestId == staleVersion || it.requestId == staleAmount })
        // 거절된 키는 쓰이지 않았다. 맞는 값으로 다시 보내면 주문이 된다.
        assertEquals(201, order.createOrder("order-10", requestId = staleVersion, contentVersion = 4, amount = 15000).statusCode())
    }

    @Test
    @DisplayName("가격이 0인 상품은 409다")
    fun rejectsFreeProduct() {
        FakeCatalog.put(FakeCatalog.Product("order-11", price = 0))

        val response = order.createOrder("order-11", amount = 0)

        assertProblem(response, 409, "ORDER-006")
    }

    @Test
    @DisplayName("입력이 규칙에 맞지 않으면 400이고 catalog를 호출하지 않는다")
    fun rejectsInvalidInput() {
        val id = UUID.randomUUID().toString()
        val bodies = listOf(
            """{"productCode":"order-12","contentVersion":3,"amount":12000}""",
            """{"requestId":null,"productCode":"order-12","contentVersion":3,"amount":12000}""",
            orderBody("not-a-uuid", "order-12"),
            orderBody(id.replace("-", ""), "order-12"),
            """{"requestId":"$id","contentVersion":3,"amount":12000}""",
            orderBody(id, ""),
            orderBody(id, "-starts-with-hyphen"),
            orderBody(id, "has space"),
            orderBody(id, "a".repeat(51)),
            """{"requestId":"$id","productCode":"order-12","amount":12000}""",
            orderBody(id, "order-12", contentVersion = 0),
            """{"requestId":"$id","productCode":"order-12","contentVersion":3}""",
            orderBody(id, "order-12", amount = -1),
        )

        bodies.forEach { body ->
            assertProblem(order.post("/orders", body), 400, "ORDER-003")
        }
        assertTrue(FakeCatalog.received.isEmpty())
    }

    @Test
    @DisplayName("JSON이 깨졌거나 타입이 틀리면 400 ORDER-900이다")
    fun rejectsMalformedBody() {
        val id = UUID.randomUUID().toString()

        assertProblem(order.post("/orders", "{"), 400, "ORDER-900")
        assertProblem(order.post("/orders", """{"requestId":"$id","productCode":"order-13","contentVersion":"three","amount":12000}"""), 400, "ORDER-900")
    }

    @Test
    @DisplayName("catalog가 5xx로 답하거나 읽을 수 없는 본문을 답하면 502이고 주문은 저장되지 않는다")
    fun failsWhenCatalogAnswersBadly() {
        FakeCatalog.put(FakeCatalog.Product("order-14"))
        val requestId = UUID.randomUUID().toString()

        FakeCatalog.failWith = 500
        assertProblem(order.createOrder("order-14", requestId = requestId), 502, "ORDER-008")
        FakeCatalog.failWith = 401
        assertProblem(order.createOrder("order-14", requestId = requestId), 502, "ORDER-008")
        FakeCatalog.failWith = 0
        // 필수 필드(snapshot)가 없다.
        FakeCatalog.detailBody = """{"productCode":"order-14","contentVersion":3}"""
        assertProblem(order.createOrder("order-14", requestId = requestId), 502, "ORDER-008")
        // 요청한 것과 다른 상품이다.
        FakeCatalog.detailBody = """{"productCode":"other","contentVersion":3,"snapshot":{"title":"t","price":12000,"currency":"KRW"}}"""
        assertProblem(order.createOrder("order-14", requestId = requestId), 502, "ORDER-008")

        assertEquals(0, orderJpaRepository.findAll().count { it.requestId == requestId })
        // catalog가 돌아오면 같은 키로 주문이 된다.
        FakeCatalog.detailBody = null
        assertEquals(201, order.createOrder("order-14", requestId = requestId).statusCode())
    }

    @Test
    @DisplayName("내부 토큰이 없거나 틀리면 401이다")
    fun rejectsUnauthenticated() {
        val body = orderBody(UUID.randomUUID().toString(), "order-15")

        assertProblem(order.post("/orders", body, token = null), 401, "ORDER-001")
        assertProblem(order.post("/orders", body, token = "not-a-jwt"), 401, "ORDER-001")
        assertProblem(order.post("/orders", body, token = InternalTokens.sign(audience = listOf("studio"))), 401, "ORDER-001")
    }

    @Test
    @DisplayName("구매자(MEMBER)가 아닌 계정과 다른 서비스는 403이다")
    fun rejectsNonMembers() {
        val body = orderBody(UUID.randomUUID().toString(), "order-16")

        assertProblem(order.post("/orders", body, token = InternalTokens.sign(accountType = "CREATOR")), 403, "ORDER-002")
        assertProblem(order.post("/orders", body, token = InternalTokens.sign(accountType = "REVIEWER")), 403, "ORDER-002")
        assertProblem(order.post("/orders", body, token = InternalTokens.signService()), 403, "ORDER-002")
        assertTrue(FakeCatalog.received.isEmpty())
    }

    @Test
    @DisplayName("규칙에 적지 않은 경로는 구매자에게도 403이다")
    fun deniesUnlistedPaths() {
        assertProblem(order.get("/internal/anything"), 403, "ORDER-002")
        assertProblem(order.get("/actuator/env"), 403, "ORDER-002")
    }
}
