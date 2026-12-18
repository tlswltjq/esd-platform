package com.esd.payment

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort

// 실제 포트에 서버를 띄우고 HTTP로 두드린다. 뼈대의 완료 조건(떠서 응답한다)을 그대로 확인한다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PaymentApplicationTest(
    @param:LocalServerPort private val port: Int,
) {
    // 메서드 이름은 ASCII로 둔다. 테스트 리포트가 메서드 이름으로 파일을 만들어, 한글 이름은 로캘에 따라 실패한다.
    @Test
    @DisplayName("떠서 health 요청에 UP으로 응답한다")
    fun respondsUpToHealthRequest() {
        val request: HttpRequest = HttpRequest.newBuilder(URI("http://localhost:$port/actuator/health")).GET().build()

        val response: HttpResponse<String> = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())

        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("\"status\":\"UP\""))
    }
}
