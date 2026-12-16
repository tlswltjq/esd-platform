package com.esd.review.api

import com.esd.review.PostgresTestConfiguration
import com.esd.review.storage.ReviewRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// studio가 떠 있지 않을 때를 본다. 가짜 studio를 세우지 않아, 테스트 기본 주소(아무도 듣지 않는 포트)를 부른다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioUnreachableApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewRepository: ReviewRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("studio에 닿지 못하면 502이고 판정은 남지 않는다. 심사는 그대로 읽을 수 있다")
    fun failsWhenStudioIsDown() {
        val id = receive()

        val approval = send("POST", "/reviews/$id/approval", InternalTokens.signAccount())
        val rejection = send("POST", "/reviews/$id/rejection", InternalTokens.signAccount(), """{"reason":"사유"}""")

        listOf(approval, rejection).forEach { response ->
            assertEquals(502, response.statusCode(), response.body())
            assertTrue(response.body().contains("\"code\":\"REVIEW-008\""), response.body())
        }
        assertEquals("REQUESTED", reviewRepository.findById(id).orElseThrow().status)
        // 행 잠금이 풀려 있다.
        val detail = send("GET", "/reviews/$id", InternalTokens.signAccount())
        assertEquals(200, detail.statusCode(), detail.body())
        assertTrue(detail.body().contains("\"status\":\"REQUESTED\""), detail.body())
    }

    private fun send(method: String, path: String, token: String, body: String? = null): HttpResponse<String> {
        val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .method(method, publisher)
            .header("Content-Type", "application/json")
            .header("X-Internal-Token", token)
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    // studio가 넘기는 경로로 심사를 하나 넣고 그 id를 돌려준다.
    private fun receive(): String {
        val id = newId("rvw")
        val body = """
            {
              "reviewRequestId": "$id",
              "requestedAt": "2026-12-15T01:02:03Z",
              "snapshot": {
                "projectId": "${newId("prj")}",
                "productCode": "game.one",
                "ownerId": "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "contentVersion": 3,
                "title": "게임 제목",
                "shortDescription": "짧은 소개",
                "thumbnailUrl": "https://example.com/thumb.png",
                "videoUrl": null,
                "content": "본문",
                "price": 12000,
                "currency": "KRW",
                "genres": ["ACTION"],
                "buildId": "${newId("bld")}",
                "buildVersion": "1.0.0",
                "buildFileName": "game.zip",
                "buildFileSize": 1024,
                "buildChecksum": "${"a".repeat(64)}"
              }
            }
        """.trimIndent()
        val response = send("POST", "/internal/review-requests", InternalTokens.sign(), body)
        assertEquals(201, response.statusCode(), response.body())
        return id
    }

    private fun newId(prefix: String): String = prefix + "_" + UUID.randomUUID().toString().replace("-", "")
}
