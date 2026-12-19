package com.esd.gateway

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

// 게이트웨이를 실제 포트에 띄우고 HTTP로 두드린다. 뒤 서비스(auth, studio, review, store, order, payment) 자리에는 가짜 HTTP 서버를 세운다.
// DB도 Docker도 쓰지 않는다. 실제 auth와 함께 띄워 확인하는 절차는 README에 있다.
@ExtendWith(OutputCaptureExtension::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayTest(
    @param:LocalServerPort private val port: Int,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @BeforeEach
    fun resetUpstream() = upstream.reset()

    // ---- 라우팅 ----

    @Test
    @DisplayName("떠서 health 요청에 UP으로 응답한다")
    fun respondsUpToHealthRequest() {
        val response = send("GET", "/actuator/health")

        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("\"status\":\"UP\""), response.body())
    }

    @Test
    @DisplayName("가입과 로그인은 토큰 없이 뒤 서비스로 넘기고, 상태·본문·Content-Type을 그대로 돌려준다")
    fun forwardsPublicRoutes() {
        upstream.reply("/accounts", FakeUpstream.Reply(201, "application/json", """{"id":"usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}"""))
        upstream.reply("/login", FakeUpstream.Reply(200, "application/json", """{"accessToken":"t","expiresIn":3600}"""))
        val body = """{"email":"a@example.com","password":"password-1234"}"""

        val signup = send("POST", "/accounts", body = body)
        val login = send("POST", "/login", body = body)

        assertEquals(201, signup.statusCode(), signup.body())
        assertEquals("""{"id":"usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}""", signup.body())
        assertEquals("application/json", signup.headers().firstValue("Content-Type").orElse(""))
        assertEquals(200, login.statusCode(), login.body())
        assertEquals("""{"accessToken":"t","expiresIn":3600}""", login.body())
        // 뒤 서비스는 같은 메서드, 같은 경로, 같은 본문을 받는다. 토큰 검사는 부르지 않는다.
        val forwarded = upstream.receivedAt("/accounts").single()
        assertEquals("POST", forwarded.method)
        assertEquals(body, forwarded.body)
        // 클라이언트는 "application/json"만 보냈다. 넘기는 요청에는 charset이 붙는다.
        // Spring이 서블릿 요청의 문자 인코딩(Boot 기본값 UTF-8)을 Content-Type에 채워 넣기 때문이다. 뜻은 같다.
        assertEquals("application/json;charset=UTF-8", forwarded.header("Content-Type"))
        assertEquals(body, upstream.receivedAt("/login").single().body)
        assertTrue(upstream.receivedAt("/tokens/introspect").isEmpty())
    }

    @Test
    @DisplayName("목록에 없는 경로와 메서드는 404이고 뒤 서비스를 부르지 않는다. 토큰 검사 API와 actuator도 열리지 않는다")
    fun rejectsUnlistedRoutes() {
        upstream.activeTokens["valid-token"] = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val unlisted = listOf(
            "POST" to "/tokens/introspect",
            "GET" to "/accounts",
            "DELETE" to "/accounts",
            "GET" to "/login",
            "POST" to "/accounts/me",
            "GET" to "/accounts/1",
            "POST" to "/accounts/",
            "GET" to "/actuator/env",
            "GET" to "/no-such-path",
            "DELETE" to "/projects/prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "PUT" to "/projects/prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "GET" to "/projects/prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/store-page",
            "GET" to "/projects/prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/builds",
            "POST" to "/projects/prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/builds/extra",
            // 서비스끼리 부르는 경로는 밖에 열지 않는다.
            "POST" to "/internal/review-requests",
            "POST" to "/internal/review-results",
            "GET" to "/internal/anything",
            // catalog는 밖에 열지 않는다.
            "POST" to "/internal/releases",
            "GET" to "/internal/products",
            "GET" to "/internal/products/my-game",
            "GET" to "/projects/prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/release-requests",
            // store는 조회만 연다.
            "POST" to "/products",
            "PUT" to "/products/my-game",
            "DELETE" to "/products/my-game",
            "GET" to "/products/my-game/builds",
            "POST" to "/genres",
            "GET" to "/genres/RPG",
            "POST" to "/reviews",
            "DELETE" to "/reviews/rvw_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "GET" to "/reviews/rvw_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/approval",
            "POST" to "/reviews/rvw_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/decision",
            // order는 생성과 조회만 연다.
            "PUT" to "/orders/ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "DELETE" to "/orders/ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "POST" to "/orders/ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "GET" to "/orders/ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/payments",
            // payment는 잔액 조회, 충전, 결제, 결제 조회만 연다.
            "POST" to "/wallet",
            "GET" to "/wallet/charges",
            "GET" to "/wallet/entries",
            "GET" to "/payments",
            "DELETE" to "/payments/pay_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "POST" to "/payments/pay_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/cancel",
            "POST" to "/internal/orders/ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/payment-admission",
            "GET" to "/",
        )

        unlisted.forEach { (method, path) ->
            val response = send(method, path, body = """{"token":"valid-token"}""", headers = mapOf("Authorization" to "Bearer valid-token"))

            assertProblem(response, 404, "GATEWAY-002", "$method $path")
        }
        assertTrue(upstream.received.isEmpty(), "뒤 서비스가 받은 요청: ${upstream.received.map { it.method + " " + it.path }}")
    }

    @Test
    @DisplayName("studio의 경로는 메서드, 경로, 쿼리, 본문을 그대로 넘기고, studio의 키로 서명한 내부 토큰을 싣는다")
    fun forwardsStudioRoutes() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        val projectId = "prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val routes = listOf(
            Triple("POST", "/projects", """{"productCode":"my-game","title":"제목"}"""),
            Triple("GET", "/projects", null),
            Triple("GET", "/projects/$projectId", null),
            Triple("PUT", "/projects/$projectId/store-page", """{"contentVersion":1}"""),
            Triple("POST", "/projects/$projectId/builds", """{"version":"1.0.0"}"""),
            Triple("POST", "/projects/$projectId/review-requests", """{"contentVersion":3}"""),
            Triple("POST", "/projects/$projectId/release-requests", """{"contentVersion":3}"""),
            Triple("GET", "/projects/$projectId/release-requests/rel_cccccccccccccccccccccccccccccccc", null),
        )

        routes.forEach { (method, path, body) ->
            upstream.reset()
            upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
            upstream.reply(path, FakeUpstream.Reply(200, "application/json", """{"ok":true}"""))

            val response = send(method, path, body = body, headers = mapOf("Authorization" to "Bearer valid-token"))

            assertEquals(200, response.statusCode(), "$method $path 응답: ${response.body()}")
            val forwarded = upstream.receivedAt(path).single()
            assertEquals(method, forwarded.method)
            assertEquals(body.orEmpty(), forwarded.body)
            assertNull(forwarded.header("Authorization"), "액세스 토큰이 뒤로 넘어갔다")
            val jwt = SignedJWT.parse(forwarded.header("X-Internal-Token"))
            assertEquals(STUDIO_KID, jwt.header.keyID)
            assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode(STUDIO_KEY))), "studio의 키로 서명하지 않았다")
            // auth의 키로는 확인되지 않는다.
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(KEY))))
            assertEquals(listOf("studio"), jwt.jwtClaimsSet.audience)
            assertEquals("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", jwt.jwtClaimsSet.subject)
            assertEquals("CREATOR", jwt.jwtClaimsSet.getStringClaim("account_type"))
        }
    }

    @Test
    @DisplayName("studio의 경로는 토큰이 없으면 401이고 뒤 서비스를 부르지 않는다")
    fun requiresLoginForStudioRoutes() {
        val projectId = "prj_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val routes = listOf(
            "POST" to "/projects",
            "GET" to "/projects",
            "GET" to "/projects/$projectId",
            "PUT" to "/projects/$projectId/store-page",
            "POST" to "/projects/$projectId/builds",
            "POST" to "/projects/$projectId/review-requests",
            "POST" to "/projects/$projectId/release-requests",
            "GET" to "/projects/$projectId/release-requests/rel_cccccccccccccccccccccccccccccccc",
        )

        routes.forEach { (method, path) ->
            assertProblem(send(method, path, body = "{}"), 401, "GATEWAY-001", "$method $path")
        }
        assertTrue(upstream.received.isEmpty(), "뒤 서비스가 받은 요청: ${upstream.received.map { it.method + " " + it.path }}")
    }

    @Test
    @DisplayName("review의 경로는 메서드, 경로, 쿼리, 본문을 그대로 넘기고, review의 키로 서명한 내부 토큰을 싣는다")
    fun forwardsReviewRoutes() {
        val reviewId = "rvw_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val routes = listOf(
            Triple("GET", "/reviews", null),
            Triple("GET", "/reviews/$reviewId", null),
            Triple("POST", "/reviews/$reviewId/approval", null),
            Triple("POST", "/reviews/$reviewId/rejection", """{"reason":"사유"}"""),
        )

        routes.forEach { (method, path, body) ->
            upstream.reset()
            upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
            upstream.reply(path, FakeUpstream.Reply(200, "application/json", """{"ok":true}"""))

            val response = send(method, path, body = body, headers = mapOf("Authorization" to "Bearer valid-token"))

            assertEquals(200, response.statusCode(), "$method $path 응답: ${response.body()}")
            val forwarded = upstream.receivedAt(path).single()
            assertEquals(method, forwarded.method)
            assertEquals(body.orEmpty(), forwarded.body)
            assertNull(forwarded.header("Authorization"), "액세스 토큰이 뒤로 넘어갔다")
            val jwt = SignedJWT.parse(forwarded.header("X-Internal-Token"))
            assertEquals(REVIEW_KID, jwt.header.keyID)
            assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode(REVIEW_KEY))), "review의 키로 서명하지 않았다")
            // auth나 studio의 키로는 확인되지 않는다.
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(KEY))))
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(STUDIO_KEY))))
            assertEquals("gateway", jwt.jwtClaimsSet.issuer)
            assertEquals(listOf("review"), jwt.jwtClaimsSet.audience)
            assertEquals("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", jwt.jwtClaimsSet.subject)
            // 계정 타입은 auth가 답한 값 그대로 싣는다. 심사자인지는 review가 본다.
            assertEquals("CREATOR", jwt.jwtClaimsSet.getStringClaim("account_type"))
        }
    }

    @Test
    @DisplayName("review의 목록은 쿼리를 그대로 넘긴다")
    fun forwardsReviewListQuery() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply("/reviews", FakeUpstream.Reply(200, "application/json", """{"items":[]}"""))

        val response = send("GET", "/reviews?page=2&size=5", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("page=2&size=5", upstream.receivedAt("/reviews").single().query)
    }

    @Test
    @DisplayName("review의 경로는 토큰이 없으면 401이고 뒤 서비스를 부르지 않는다")
    fun requiresLoginForReviewRoutes() {
        val reviewId = "rvw_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val routes = listOf(
            "GET" to "/reviews",
            "GET" to "/reviews/$reviewId",
            "POST" to "/reviews/$reviewId/approval",
            "POST" to "/reviews/$reviewId/rejection",
        )

        routes.forEach { (method, path) ->
            assertProblem(send(method, path, body = "{}"), 401, "GATEWAY-001", "$method $path")
        }
        assertTrue(upstream.received.isEmpty(), "뒤 서비스가 받은 요청: ${upstream.received.map { it.method + " " + it.path }}")
    }

    @Test
    @DisplayName("order의 경로는 메서드, 경로, 본문을 그대로 넘기고, order의 키로 서명한 내부 토큰을 싣는다")
    fun forwardsOrderRoutes() {
        val orderId = "ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val routes = listOf(
            Triple("POST", "/orders", """{"requestId":"0b0e7c0e-6f0a-4a57-9d55-0f3f3a3c1a11","productCode":"my-game","contentVersion":3,"amount":12000}"""),
            Triple("GET", "/orders", null),
            Triple("GET", "/orders/$orderId", null),
        )

        routes.forEach { (method, path, body) ->
            upstream.reset()
            upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
            upstream.reply(path, FakeUpstream.Reply(200, "application/json", """{"ok":true}"""))

            val response = send(method, path, body = body, headers = mapOf("Authorization" to "Bearer valid-token"))

            assertEquals(200, response.statusCode(), "$method $path 응답: ${response.body()}")
            val forwarded = upstream.receivedAt(path).single()
            assertEquals(method, forwarded.method)
            assertEquals(body.orEmpty(), forwarded.body)
            assertNull(forwarded.header("Authorization"), "액세스 토큰이 뒤로 넘어갔다")
            val jwt = SignedJWT.parse(forwarded.header("X-Internal-Token"))
            assertEquals(ORDER_KID, jwt.header.keyID)
            assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode(ORDER_KEY))), "order의 키로 서명하지 않았다")
            // 다른 서비스의 키로는 확인되지 않는다.
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(KEY))))
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(STUDIO_KEY))))
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(REVIEW_KEY))))
            assertEquals("gateway", jwt.jwtClaimsSet.issuer)
            assertEquals(listOf("order"), jwt.jwtClaimsSet.audience)
            assertEquals("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", jwt.jwtClaimsSet.subject)
            // 계정 타입은 auth가 답한 값 그대로 싣는다. 구매자인지는 order가 본다.
            assertEquals("CREATOR", jwt.jwtClaimsSet.getStringClaim("account_type"))
        }
    }

    @Test
    @DisplayName("order의 생성 응답은 상태 코드(201)와 본문을 그대로 돌려준다")
    fun passesOrderCreated() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply("/orders", FakeUpstream.Reply(201, "application/json", """{"id":"ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","status":"PENDING"}"""))

        val response = send("POST", "/orders", body = "{}", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertEquals(201, response.statusCode(), response.body())
        assertEquals("""{"id":"ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","status":"PENDING"}""", response.body())
    }

    @Test
    @DisplayName("order의 목록은 쿼리를 그대로 넘긴다")
    fun forwardsOrderListQuery() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply("/orders", FakeUpstream.Reply(200, "application/json", """{"items":[]}"""))

        val response = send("GET", "/orders?page=2&size=5", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("page=2&size=5", upstream.receivedAt("/orders").single().query)
    }

    @Test
    @DisplayName("order의 경로는 토큰이 없으면 401이고 뒤 서비스를 부르지 않는다")
    fun requiresLoginForOrderRoutes() {
        val routes = listOf(
            "POST" to "/orders",
            "GET" to "/orders",
            "GET" to "/orders/ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        )

        routes.forEach { (method, path) ->
            assertProblem(send(method, path, body = "{}"), 401, "GATEWAY-001", "$method $path")
        }
        assertTrue(upstream.received.isEmpty(), "뒤 서비스가 받은 요청: ${upstream.received.map { it.method + " " + it.path }}")
    }

    @Test
    @DisplayName("order의 4xx는 다른 뒤 서비스와 같은 정책으로 넘긴다")
    fun passesOrder4xx() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply(
            "/orders",
            FakeUpstream.Reply(
                409,
                "application/problem+json",
                """{"type":"about:blank","title":"Conflict","status":409,"detail":"상품의 내용이나 가격이 바뀌었습니다. 다시 조회해 주세요.","code":"ORDER-005","traceId":"aaaaaaaaaaaaaaaa"}""",
            ),
        )

        val response = send("POST", "/orders", body = "{}", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertProblem(response, 409, "ORDER-005")
    }

    @Test
    @DisplayName("payment의 경로는 메서드, 경로, 본문을 그대로 넘기고, payment의 키로 서명한 내부 토큰을 싣는다")
    fun forwardsPaymentRoutes() {
        val routes = listOf(
            Triple("GET", "/wallet", null),
            Triple("POST", "/wallet/charges", """{"requestId":"0b0e7c0e-6f0a-4a57-9d55-0f3f3a3c1a11","amount":10000}"""),
            Triple("POST", "/payments", """{"orderId":"ord_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}"""),
            Triple("GET", "/payments/pay_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", null),
        )

        routes.forEach { (method, path, body) ->
            upstream.reset()
            upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
            upstream.reply(path, FakeUpstream.Reply(200, "application/json", """{"ok":true}"""))

            val response = send(method, path, body = body, headers = mapOf("Authorization" to "Bearer valid-token"))

            assertEquals(200, response.statusCode(), "$method $path 응답: ${response.body()}")
            val forwarded = upstream.receivedAt(path).single()
            assertEquals(method, forwarded.method)
            assertEquals(body.orEmpty(), forwarded.body)
            assertNull(forwarded.header("Authorization"), "액세스 토큰이 뒤로 넘어갔다")
            val jwt = SignedJWT.parse(forwarded.header("X-Internal-Token"))
            assertEquals(PAYMENT_KID, jwt.header.keyID)
            assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode(PAYMENT_KEY))), "payment의 키로 서명하지 않았다")
            // 다른 서비스의 키로는 확인되지 않는다.
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(KEY))))
            assertFalse(jwt.verify(MACVerifier(Base64.getDecoder().decode(ORDER_KEY))))
            assertEquals("gateway", jwt.jwtClaimsSet.issuer)
            assertEquals(listOf("payment"), jwt.jwtClaimsSet.audience)
            assertEquals("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", jwt.jwtClaimsSet.subject)
        }
    }

    @Test
    @DisplayName("payment의 결제 응답은 상태 코드(201)와 본문을 그대로 돌려준다")
    fun passesPaymentCreated() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply("/payments", FakeUpstream.Reply(201, "application/json", """{"id":"pay_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","status":"PAID"}"""))

        val response = send("POST", "/payments", body = "{}", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertEquals(201, response.statusCode(), response.body())
        assertEquals("""{"id":"pay_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","status":"PAID"}""", response.body())
    }

    @Test
    @DisplayName("payment의 경로는 토큰이 없으면 401이고 뒤 서비스를 부르지 않는다")
    fun requiresLoginForPaymentRoutes() {
        val routes = listOf(
            "GET" to "/wallet",
            "POST" to "/wallet/charges",
            "POST" to "/payments",
            "GET" to "/payments/pay_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        )

        routes.forEach { (method, path) ->
            assertProblem(send(method, path, body = "{}"), 401, "GATEWAY-001", "$method $path")
        }
        assertTrue(upstream.received.isEmpty(), "뒤 서비스가 받은 요청: ${upstream.received.map { it.method + " " + it.path }}")
    }

    @Test
    @DisplayName("payment의 4xx는 다른 뒤 서비스와 같은 정책으로 넘긴다")
    fun passesPayment4xx() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply(
            "/payments",
            FakeUpstream.Reply(
                409,
                "application/problem+json",
                """{"type":"about:blank","title":"Conflict","status":409,"detail":"잔액이 부족합니다.","code":"PAYMENT-010","traceId":"aaaaaaaaaaaaaaaa"}""",
            ),
        )

        val response = send("POST", "/payments", body = "{}", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertProblem(response, 409, "PAYMENT-010")
    }

    @Test
    @DisplayName("store의 경로는 로그인 없이 넘긴다. 토큰 검사를 호출하지 않고 내부 토큰도 싣지 않는다")
    fun forwardsStoreRoutesAnonymously() {
        val paths = listOf("/products", "/products/my-game", "/genres")

        paths.forEach { path ->
            upstream.reset()
            upstream.reply(path, FakeUpstream.Reply(200, "application/json", """{"ok":true}"""))

            val response = send("GET", path)

            assertEquals(200, response.statusCode(), "GET $path 응답: ${response.body()}")
            assertEquals("""{"ok":true}""", response.body())
            val forwarded = upstream.receivedAt(path).single()
            assertEquals("GET", forwarded.method)
            assertNull(forwarded.header("X-Internal-Token"), "내부 토큰이 실렸다")
            assertTrue(upstream.receivedAt("/tokens/introspect").isEmpty())
        }
    }

    @Test
    @DisplayName("store의 경로는 토큰을 함께 보내도 검사하지 않고, 액세스 토큰과 밖에서 온 내부 토큰을 넘기지 않는다")
    fun dropsCredentialsOnStoreRoutes() {
        upstream.reply("/products", FakeUpstream.Reply(200, "application/json", """{"items":[]}"""))

        // 유효하지 않은 토큰이어도 익명 경로라 401이 아니다.
        val response = send(
            "GET",
            "/products",
            headers = mapOf("Authorization" to "Bearer expired-or-unknown", "X-Internal-Token" to "forged.internal.token"),
        )

        assertEquals(200, response.statusCode(), response.body())
        val forwarded = upstream.receivedAt("/products").single()
        assertNull(forwarded.header("Authorization"))
        assertNull(forwarded.header("X-Internal-Token"))
        assertTrue(upstream.receivedAt("/tokens/introspect").isEmpty())
    }

    @Test
    @DisplayName("store의 목록은 쿼리를 그대로 넘긴다")
    fun forwardsStoreListQuery() {
        upstream.reply("/products", FakeUpstream.Reply(200, "application/json", """{"items":[]}"""))

        val response = send("GET", "/products?page=1&size=5&q=%EA%B2%8C%EC%9E%84&genres=RPG,ACTION&genres=PUZZLE&sort=PRICE_ASC")

        assertEquals(200, response.statusCode(), response.body())
        // 값은 같고 인코딩만 다르다. 게이트웨이가 쿼리를 다시 인코딩하면서 쉼표가 %2C가 된다. store는 디코딩한 값으로 읽는다.
        // 이미 인코딩된 한글은 두 번 인코딩되지 않는다.
        assertEquals(
            "page=1&size=5&q=%EA%B2%8C%EC%9E%84&genres=RPG%2CACTION&genres=PUZZLE&sort=PRICE_ASC",
            upstream.receivedAt("/products").single().query,
        )
    }

    @Test
    @DisplayName("store의 4xx는 다른 뒤 서비스와 같은 정책으로 넘긴다")
    fun passesStore4xx() {
        upstream.reply(
            "/products/no-such-game",
            FakeUpstream.Reply(
                404,
                "application/problem+json",
                """{"type":"about:blank","title":"Not Found","status":404,"detail":"상품을 찾을 수 없습니다.","code":"STORE-001","traceId":"aaaaaaaaaaaaaaaa"}""",
            ),
        )

        val response = send("GET", "/products/no-such-game")

        assertProblem(response, 404, "STORE-001")
        assertNotEquals("aaaaaaaaaaaaaaaa", traceIdOf(response.body()))
    }

    // ---- 토큰 검사와 내부 토큰 ----

    @Test
    @DisplayName("유효한 토큰이면 auth에 물은 뒤, 서명한 내부 토큰을 실어 넘긴다. 액세스 토큰은 넘기지 않는다")
    fun forwardsSignedIdentityForValidToken() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply("/accounts/me", FakeUpstream.Reply(200, "application/json", """{"id":"usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","email":"a@example.com"}"""))
        val before = Instant.now()

        val response = send("GET", "/accounts/me", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("""{"id":"usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","email":"a@example.com"}""", response.body())
        // auth에 토큰을 본문으로 물었다.
        assertEquals("""{"token":"valid-token"}""", upstream.receivedAt("/tokens/introspect").single().body)
        val forwarded = upstream.receivedAt("/accounts/me").single()
        assertNull(forwarded.header("Authorization"), "액세스 토큰이 뒤로 넘어갔다")
        // 내부 토큰은 약속(README "내부 토큰")대로다.
        val jwt = SignedJWT.parse(forwarded.header("X-Internal-Token"))
        assertEquals(JWSAlgorithm.HS256, jwt.header.algorithm)
        assertEquals(KID, jwt.header.keyID)
        assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode(KEY))), "서명이 맞지 않는다")
        val claims = jwt.jwtClaimsSet
        assertEquals("gateway", claims.issuer)
        assertEquals(listOf("auth"), claims.audience)
        assertEquals("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", claims.subject)
        assertEquals("CREATOR", claims.getStringClaim("account_type"))
        val lifetime = Duration.between(claims.issueTime.toInstant(), claims.expirationTime.toInstant())
        assertEquals(Duration.ofSeconds(60), lifetime)
        assertFalse(claims.issueTime.toInstant().isBefore(before.minusSeconds(2)))
        // 내부 토큰에 액세스 토큰이 들어 있지 않다.
        assertFalse(forwarded.header("X-Internal-Token")!!.contains("valid-token"))
    }

    @Test
    @DisplayName("토큰이 없거나 모양이 틀리면 401이고, auth도 뒤 서비스도 부르지 않는다")
    fun rejectsMissingToken() {
        upstream.activeTokens["valid-token"] = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val headers = listOf(
            emptyMap(),
            mapOf("Authorization" to "valid-token"),
            mapOf("Authorization" to "Basic valid-token"),
            mapOf("Authorization" to "Bearer "),
            mapOf("X-Account-Id" to "1"),
        )

        headers.forEach { header ->
            val response = send("GET", "/accounts/me", headers = header)

            assertProblem(response, 401, "GATEWAY-001", "헤더: $header")
            assertEquals("Bearer", response.headers().firstValue("WWW-Authenticate").orElse(""))
        }
        assertTrue(upstream.received.isEmpty())
    }

    @Test
    @DisplayName("auth가 유효하지 않다고 답한 토큰은 401이고 뒤 서비스를 부르지 않는다. 없는 토큰과 응답이 같다")
    fun rejectsInactiveToken() {
        val missing = send("GET", "/accounts/me")

        val inactive = send("GET", "/accounts/me", headers = mapOf("Authorization" to "Bearer expired-or-unknown"))

        assertProblem(inactive, 401, "GATEWAY-001")
        assertEquals(withoutTraceId(missing.body()), withoutTraceId(inactive.body()))
        assertEquals(1, upstream.receivedAt("/tokens/introspect").size)
        assertTrue(upstream.receivedAt("/accounts/me").isEmpty())
    }

    @Test
    @DisplayName("밖에서 적어 보낸 내부 토큰은 버린다. 로그인이 필요 없는 경로에서도, 유효한 토큰과 함께 보내도 넘기지 않는다")
    fun dropsInternalTokenFromOutside() {
        upstream.activeTokens["valid-token"] = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        upstream.reply("/accounts/me", FakeUpstream.Reply(200, "application/json", "{}"))
        upstream.reply("/login", FakeUpstream.Reply(200, "application/json", "{}"))
        val forged = "forged.internal.token"

        send("POST", "/login", body = "{}", headers = mapOf("X-Internal-Token" to forged, "Authorization" to "Bearer whatever"))
        send("GET", "/accounts/me", headers = mapOf("X-Internal-Token" to forged, "Authorization" to "Bearer valid-token"))
        val withoutLogin = send("GET", "/accounts/me", headers = mapOf("X-Internal-Token" to forged))

        val login = upstream.receivedAt("/login").single()
        assertNull(login.header("X-Internal-Token"))
        assertNull(login.header("Authorization"))
        // 게이트웨이가 만든 것 하나만 간다.
        val me = upstream.receivedAt("/accounts/me").single()
        assertEquals(1, me.headers["x-internal-token"]!!.size)
        assertNotEquals(forged, me.header("X-Internal-Token"))
        assertEquals("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", SignedJWT.parse(me.header("X-Internal-Token")).jwtClaimsSet.subject)
        assertProblem(withoutLogin, 401, "GATEWAY-001")
    }

    @Test
    @DisplayName("토큰 검사에서 auth가 오류로 답하거나 알 수 없는 답을 하면 401이 아니라 502다")
    fun answersBadGatewayWhenIntrospectionFails() {
        val brokenAnswers = listOf(
            FakeUpstream.Reply(500, "application/problem+json", """{"code":"AUTH-999","detail":"x","status":500}"""),
            FakeUpstream.Reply(404, "text/html", "<h1>not found</h1>"),
            FakeUpstream.Reply(200, "application/json", "not json"),
            FakeUpstream.Reply(200, "application/json", """{"active":true}"""),
            FakeUpstream.Reply(200, "text/plain", "ok"),
        )

        brokenAnswers.forEach { answer ->
            upstream.reset()
            upstream.reply("/tokens/introspect", answer)

            val response = send("GET", "/accounts/me", headers = mapOf("Authorization" to "Bearer valid-token"))

            assertProblem(response, 502, "GATEWAY-003", "auth의 답: ${answer.status} ${answer.body}")
            assertTrue(upstream.receivedAt("/accounts/me").isEmpty())
        }
    }

    // ---- 뒤 서비스의 오류 ----

    @Test
    @DisplayName("뒤 서비스의 4xx는 허용한 필드만 남기고 넘긴다. traceId는 게이트웨이의 것이다")
    fun passesOnlyAllowedFieldsOf4xx() {
        upstream.reply(
            "/accounts",
            FakeUpstream.Reply(
                409,
                "application/problem+json",
                """{"type":"about:blank","title":"Conflict","status":409,"detail":"이미 가입된 이메일입니다.","code":"AUTH-004",""" +
                    """"traceId":"aaaaaaaaaaaaaaaa","instance":"/accounts","debug":"select * from account","email":"a@example.com"}""",
            ),
        )

        val response = send("POST", "/accounts", body = "{}")

        assertEquals(409, response.statusCode(), response.body())
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""))
        val traceId = traceIdOf(response.body())
        assertNotNull(traceId, response.body())
        assertNotEquals("aaaaaaaaaaaaaaaa", traceId)
        assertEquals(
            """{"type":"about:blank","title":"Conflict","status":409,"detail":"이미 가입된 이메일입니다.","code":"AUTH-004","traceId":"-"}""",
            withoutTraceId(response.body()),
        )
    }

    @Test
    @DisplayName("뒤 서비스의 4xx가 약속한 모양이 아니면 상태 코드만 살려 다시 만든다")
    fun rebuildsMalformed4xx() {
        val malformed = listOf(
            FakeUpstream.Reply(400, "text/html", "<h1>Bad Request</h1><p>secret-internal-detail</p>"),
            FakeUpstream.Reply(422, "application/json", """{"code":"AUTH-001","detail":"secret-internal-detail"}"""),
            FakeUpstream.Reply(400, "application/problem+json", "secret-internal-detail"),
            FakeUpstream.Reply(400, "application/problem+json", """{"title":"no code","detail":"secret-internal-detail"}"""),
            FakeUpstream.Reply(400, "application/problem+json", """{"code":{"nested":"secret-internal-detail"},"detail":"x"}"""),
            FakeUpstream.Reply(400, "application/problem+json", """{"code":"AUTH-001","detail":"${"secret-internal-detail".repeat(1000)}"}"""),
            FakeUpstream.Reply(403),
        )

        malformed.forEach { reply ->
            upstream.reply("/accounts", reply)

            val response = send("POST", "/accounts", body = "{}")

            assertProblem(response, reply.status, "GATEWAY-006", "뒤 서비스의 답: ${reply.contentType} ${reply.body.take(60)}")
            assertFalse(response.body().contains("secret-internal-detail"), response.body())
        }
    }

    @Test
    @DisplayName("뒤 서비스의 5xx는 본문과 코드를 버리고 게이트웨이의 코드로 다시 만든다. 상태 코드는 살린다")
    fun hidesUpstream5xx(output: CapturedOutput) {
        listOf(500, 503).forEach { status ->
            upstream.reply(
                "/login",
                FakeUpstream.Reply(
                    status,
                    "application/problem+json",
                    """{"type":"about:blank","title":"x","status":$status,"detail":"connection to 10.0.0.5 refused","code":"AUTH-999","traceId":"aaaaaaaaaaaaaaaa"}""",
                ),
            )

            val response = send("POST", "/login", body = "{}")

            assertProblem(response, status, "GATEWAY-005")
            assertFalse(response.body().contains("10.0.0.5"), response.body())
            assertFalse(response.body().contains("AUTH-999"), response.body())
            // 로그에는 응답과 같은 traceId로 남는다.
            val traceId = traceIdOf(response.body())!!
            assertTrue(output.all.lines().any { it.contains("뒤 서비스가 ${status}로 답했다") && it.contains(traceId) }, "로그에 없다: $traceId")
        }
    }

    @Test
    @DisplayName("뒤 서비스가 응답 상한 안에 답하지 않으면 504다")
    fun answersGatewayTimeoutWhenUpstreamIsSlow() {
        // 테스트의 응답 상한은 1초다.
        upstream.reply("/login", FakeUpstream.Reply(200, "application/json", "{}", delayMillis = 2500))
        val started = Instant.now()

        val response = send("POST", "/login", body = "{}")

        assertProblem(response, 504, "GATEWAY-004")
        assertTrue(Duration.between(started, Instant.now()) < Duration.ofMillis(2400), "상한을 넘겨 기다렸다")
    }

    @Test
    @DisplayName("토큰 검사가 응답 상한 안에 끝나지 않으면 504이고 뒤 서비스를 부르지 않는다")
    fun answersGatewayTimeoutWhenIntrospectionIsSlow() {
        upstream.reply("/tokens/introspect", FakeUpstream.Reply(200, "application/json", """{"active":true,"accountId":"usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","accountType":"MEMBER"}""", delayMillis = 2500))

        val response = send("GET", "/accounts/me", headers = mapOf("Authorization" to "Bearer valid-token"))

        assertProblem(response, 504, "GATEWAY-004")
        assertTrue(upstream.receivedAt("/accounts/me").isEmpty())
    }

    @Test
    @DisplayName("토큰이 유효하다는 답에 계정 id나 계정 타입이 빠져 있으면 502이고 뒤 서비스를 부르지 않는다")
    fun answersBadGatewayWhenIntrospectionAnswerIsIncomplete() {
        listOf(
            """{"active":true,"accountType":"MEMBER"}""",
            """{"active":true,"accountId":"usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}""",
        ).forEach { answer ->
            upstream.reply("/tokens/introspect", FakeUpstream.Reply(200, "application/json", answer))

            val response = send("GET", "/accounts/me", headers = mapOf("Authorization" to "Bearer valid-token"))

            assertProblem(response, 502, "GATEWAY-003")
            assertTrue(upstream.receivedAt("/accounts/me").isEmpty(), "답: $answer")
        }
    }

    // ---- traceId ----

    @Test
    @DisplayName("게이트웨이가 traceId를 시작해 토큰 검사와 뒤 서비스에 같은 값을 전파한다. 오류 응답의 traceId와 같다")
    fun propagatesTraceId() {
        upstream.activeTokens["valid-token"] = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        upstream.reply("/accounts/me", FakeUpstream.Reply(500))

        val response = send("GET", "/accounts/me", headers = mapOf("Authorization" to "Bearer valid-token"))

        val traceId = traceIdOf(response.body())
        assertNotNull(traceId, response.body())
        // W3C traceparent: 버전-traceId(32자)-spanId-플래그
        val introspect = upstream.receivedAt("/tokens/introspect").single().header("traceparent")
        val forwarded = upstream.receivedAt("/accounts/me").single().header("traceparent")
        assertNotNull(introspect, "토큰 검사에 traceparent가 없다")
        assertNotNull(forwarded, "뒤 서비스로 넘긴 요청에 traceparent가 없다")
        assertEquals(traceId!!.padStart(32, '0'), introspect!!.split("-")[1])
        assertEquals(traceId.padStart(32, '0'), forwarded!!.split("-")[1])
    }

    @Test
    @DisplayName("밖에서 들어온 추적 헤더는 이어받지 않는다")
    fun ignoresTraceHeadersFromOutside() {
        upstream.reply("/login", FakeUpstream.Reply(500))
        val outsideTraceId = "4bf92f3577b34da6a3ce929d0e0e4736"

        val response = send(
            "POST",
            "/login",
            body = "{}",
            headers = mapOf(
                "traceparent" to "00-$outsideTraceId-00f067aa0ba902b7-01",
                "tracestate" to "vendor=outside",
                "b3" to "$outsideTraceId-00f067aa0ba902b7-1",
                "X-B3-TraceId" to outsideTraceId,
                "X-B3-SpanId" to "00f067aa0ba902b7",
            ),
        )

        val forwarded = upstream.receivedAt("/login").single()
        assertFalse(response.body().contains(outsideTraceId), response.body())
        assertFalse(forwarded.header("traceparent")!!.contains(outsideTraceId), forwarded.header("traceparent"))
        assertNull(forwarded.header("tracestate"))
        assertNull(forwarded.header("b3"))
        assertNull(forwarded.header("x-b3-traceid"))
    }

    // ---- 도우미 ----

    private fun assertProblem(response: HttpResponse<String>, status: Int, code: String, message: String = "") {
        val body = response.body()
        assertEquals(status, response.statusCode(), "$message 응답: $body")
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""), "$message 응답: $body")
        assertTrue(body.contains("\"type\":\"about:blank\""), body)
        assertTrue(body.contains("\"status\":$status"), body)
        assertTrue(Regex(""""title":"[^"]+"""").containsMatchIn(body), body)
        assertTrue(Regex(""""detail":"[^"]+"""").containsMatchIn(body), body)
        assertTrue(body.contains("\"code\":\"$code\""), "$message 응답: $body")
        assertTrue(Regex(""""traceId":"[0-9a-f]{16,32}"""").containsMatchIn(body), body)
        assertFalse(body.contains("instance"), body)
    }

    private fun send(method: String, path: String, body: String? = null, headers: Map<String, String> = emptyMap()): HttpResponse<String> {
        val publisher = if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body)
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).method(method, publisher)
        if (body != null) {
            builder.header("Content-Type", "application/json")
        }
        headers.forEach { (name, value) -> builder.header(name, value) }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun traceIdOf(body: String): String? = Regex(""""traceId":"([0-9a-f]{16,32})"""").find(body)?.groupValues?.get(1)

    private fun withoutTraceId(body: String): String = body.replace(Regex(""""traceId":"[0-9a-f]+""""), "\"traceId\":\"-\"")

    companion object {
        const val KID = "test-key"

        // 테스트용 키. base64로 적은 32바이트다. 운영 키가 아니다.
        const val KEY = "dGVzdC1rZXktMS10ZXN0LWtleS0xLXRlc3Qta2V5LTE="

        const val STUDIO_KID = "test-studio-key"
        const val STUDIO_KEY = "dGVzdC1rZXktMi10ZXN0LWtleS0yLXRlc3Qta2V5LTI="

        const val REVIEW_KID = "test-review-key"
        const val REVIEW_KEY = "dGVzdC1rZXktMy10ZXN0LWtleS0zLXRlc3Qta2V5LTM="

        const val ORDER_KID = "test-order-key"
        const val ORDER_KEY = "dGVzdC1rZXktNC10ZXN0LWtleS00LXRlc3Qta2V5LTQ="

        const val PAYMENT_KID = "test-payment-key"
        const val PAYMENT_KEY = "dGVzdC1rZXktNS10ZXN0LWtleS01LXRlc3Qta2V5LTU="

        val upstream = FakeUpstream()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("gateway.auth.url") { "http://127.0.0.1:${upstream.port}" }
            registry.add("gateway.auth.internal-token.kid") { KID }
            registry.add("gateway.auth.internal-token.key") { KEY }
            // studio 자리에도 같은 가짜 서버를 세운다. 키는 auth의 것과 다르다.
            registry.add("gateway.studio.url") { "http://127.0.0.1:${upstream.port}" }
            registry.add("gateway.studio.internal-token.kid") { STUDIO_KID }
            registry.add("gateway.studio.internal-token.key") { STUDIO_KEY }
            registry.add("gateway.review.url") { "http://127.0.0.1:${upstream.port}" }
            registry.add("gateway.review.internal-token.kid") { REVIEW_KID }
            registry.add("gateway.review.internal-token.key") { REVIEW_KEY }
            registry.add("gateway.store.url") { "http://127.0.0.1:${upstream.port}" }
            registry.add("gateway.order.url") { "http://127.0.0.1:${upstream.port}" }
            registry.add("gateway.order.internal-token.kid") { ORDER_KID }
            registry.add("gateway.order.internal-token.key") { ORDER_KEY }
            registry.add("gateway.payment.url") { "http://127.0.0.1:${upstream.port}" }
            registry.add("gateway.payment.internal-token.kid") { PAYMENT_KID }
            registry.add("gateway.payment.internal-token.key") { PAYMENT_KEY }
            // 시간 초과 테스트가 오래 걸리지 않게 상한을 줄인다.
            registry.add("spring.http.clients.read-timeout") { "1s" }
        }

        @JvmStatic
        @AfterAll
        fun stopUpstream() = upstream.stop()

        // 아무도 듣지 않는 포트 하나. 열었다 닫아서 얻는다.
        fun closedPort(): Int = ServerSocket(0).use { it.localPort }
    }
}
