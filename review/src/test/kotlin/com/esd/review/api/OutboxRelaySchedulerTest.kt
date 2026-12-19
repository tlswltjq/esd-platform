package com.esd.review.api

import com.esd.review.PostgresTestConfiguration
import com.esd.review.storage.ReviewJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.annotation.DirtiesContext

// relay의 주기 실행을 켠 서버를 띄운다. 다른 테스트의 전달을 가로채지 않게 이 클래스가 끝나면 컨텍스트를 닫는다.
@Tag("db")
@DirtiesContext
@Import(PostgresTestConfiguration::class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["esd.outbox.enabled=true", "esd.outbox.interval=200ms"],
)
class OutboxRelaySchedulerTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewJpaRepository: ReviewJpaRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("즉시 발행에 실패한 판정 결과를 심사자가 다시 판정하지 않아도 scheduler가 발행한다")
    fun deliversOnSchedule() {
        val id = receive()
        FakeStudio.reset()
        FakeStudio.failPublish = true
        assertEquals(200, send("POST", "/reviews/$id/approval", InternalTokens.signAccount(), null).statusCode())
        assertEquals("APPROVED", reviewJpaRepository.findById(id).orElseThrow().status)

        FakeStudio.failPublish = false
        val deadline = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < deadline && FakeStudio.receivedFor(id).isEmpty()) {
            Thread.sleep(100)
        }

        assertEquals(1, FakeStudio.receivedFor(id).size)
        FakeStudio.reset()
    }

    private fun send(method: String, path: String, token: String, body: String?): HttpResponse<String> {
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
