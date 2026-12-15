package com.esd.auth.api

import com.esd.auth.PostgresTestConfiguration
import com.esd.auth.application.RegisterAccount
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.BDDMockito.given
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.bean.override.mockito.MockitoBean

// 예상하지 못한 예외가 났을 때의 응답과 로그를 본다. 운영 코드에 일부러 실패하는 길을 내지 않고,
// 테스트에서 RegisterAccount를 실패하는 가짜로 바꾼다.
@Tag("db")
@ExtendWith(OutputCaptureExtension::class)
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UnexpectedErrorApiTest(
    @param:LocalServerPort private val port: Int,
) {
    @MockitoBean
    private lateinit var registerAccount: RegisterAccount

    @Test
    @DisplayName("예상하지 못한 예외는 500이고, 원인은 응답에 싣지 않고 로그에 traceId와 함께 남긴다")
    fun hidesCauseAndLinksLogByTraceId(output: CapturedOutput) {
        val internalDetail = "connection to 10.0.0.5 refused"
        val email = "unexpected@example.com"
        val rawPassword = "unexpected-password"
        given(registerAccount.execute(anyString(), anyString(), anyString(), anyString())).willThrow(IllegalStateException(internalDetail))

        val request = HttpRequest.newBuilder(URI("http://localhost:$port/accounts"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("""{"loginId":"unexpected","type":"MEMBER","email":"$email","password":"$rawPassword"}"""))
            .build()
        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        val body = response.body()

        assertEquals(500, response.statusCode(), body)
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""), body)
        assertTrue(body.contains("\"code\":\"AUTH-999\""), body)
        assertFalse(body.contains(internalDetail), body)
        assertFalse(body.contains("IllegalStateException"), body)
        assertFalse(body.contains(email), body)
        assertFalse(body.contains(rawPassword), body)
        assertFalse(body.contains("instance"), body)

        val traceId = Regex(""""traceId":"([0-9a-f]{16,32})"""").find(body)?.groupValues?.get(1)
        assertNotNull(traceId, body)
        // 원인은 로그에 있고, 그 줄에 응답과 같은 traceId가 찍힌다.
        val errorLine = output.all.lines().firstOrNull { it.contains("처리하지 못한 예외") }
        assertNotNull(errorLine, "오류 로그가 없다")
        assertTrue(errorLine!!.contains(traceId!!), errorLine)
        assertTrue(output.all.contains(internalDetail))
        assertFalse(output.all.contains(rawPassword))
    }
}
