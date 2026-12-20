package com.esd.studio.api

import com.esd.studio.TestKafka
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

// API 테스트가 실제 포트의 studio를 HTTP로 부를 때 쓴다. 게이트웨이 대신 테스트가 서명한 내부 토큰을 싣는다.
class StudioClient(private val port: Int) {
    private val client: HttpClient = HttpClient.newHttpClient()

    fun get(path: String, token: String? = creatorToken()): HttpResponse<String> = send("GET", path, null, token)

    fun post(path: String, body: String, token: String? = creatorToken()): HttpResponse<String> = send("POST", path, body, token)

    fun put(path: String, body: String, token: String? = creatorToken()): HttpResponse<String> = send("PUT", path, body, token)

    // 프로젝트를 만들고 id를 돌려준다.
    fun createProject(productCode: String, token: String = creatorToken()): String {
        val response = post("/projects", """{"productCode":"$productCode","title":"$productCode 제목"}""", token)
        assertEquals(201, response.statusCode(), response.body())
        return field(response, "id")
    }

    // 심사를 요청할 수 있게 스토어 페이지를 채우고 빌드를 올린다. 끝난 뒤의 버전은 3이다.
    fun makeReady(projectId: String, token: String = creatorToken()) {
        assertEquals(200, put("/projects/$projectId/store-page", storePageBody(contentVersion = 1), token).statusCode())
        assertEquals(201, post("/projects/$projectId/builds", buildBody("1.0.0"), token).statusCode())
    }

    private fun send(method: String, path: String, body: String?, token: String?): HttpResponse<String> {
        val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).method(method, publisher)
        if (body != null) {
            builder.header("Content-Type", "application/json")
        }
        if (token != null) {
            builder.header("X-Internal-Token", token)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    companion object {
        const val CREATOR_A = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val CREATOR_B = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

        fun creatorToken(accountId: String = CREATOR_A): String = InternalTokens.sign(subject = accountId, accountType = "CREATOR")

        // review 대신 심사 결과를 topic review.review-decided에 발행하고, studio가 읽을 때까지 기다린다.
        // key는 본문의 심사 요청 id다(없으면 null).
        fun publishReviewResult(body: String) {
            val key = Regex(""""reviewRequestId":"([^"]*)"""").find(body)?.groupValues?.get(1)
            TestKafka.publish("review.review-decided", key, body)
            check(TestKafka.awaitConsumed("review.review-decided")) { "studio가 심사 결과를 읽지 않았다" }
        }

        // review 대신 "이 심사 요청은 받을 수 없다"를 topic review.review-request-rejected에 발행하고, studio가 읽을 때까지 기다린다.
        fun publishReviewRequestRejected(body: String, key: String? = null) {
            TestKafka.publish("review.review-request-rejected", key, body)
            check(TestKafka.awaitConsumed("review.review-request-rejected")) { "studio가 심사 요청의 거절을 읽지 않았다" }
        }

        // catalog 대신 출시 완료를 topic catalog.release-completed에 발행하고, studio가 읽을 때까지 기다린다.
        fun publishReleaseCompleted(body: String, key: String? = null) {
            TestKafka.publish("catalog.release-completed", key, body)
            check(TestKafka.awaitConsumed("catalog.release-completed")) { "studio가 출시 완료를 읽지 않았다" }
        }

        // catalog 대신 "이 출시 요청은 받을 수 없다"를 topic catalog.release-rejected에 발행하고, studio가 읽을 때까지 기다린다.
        fun publishReleaseRejected(body: String, key: String? = null) {
            TestKafka.publish("catalog.release-rejected", key, body)
            check(TestKafka.awaitConsumed("catalog.release-rejected")) { "studio가 출시 요청의 거절을 읽지 않았다" }
        }

        fun memberToken(accountId: String = CREATOR_A): String = InternalTokens.sign(subject = accountId, accountType = "MEMBER")

        fun storePageBody(
            contentVersion: Long,
            title: String = "내 게임",
            shortDescription: String = "짧은 소개",
            thumbnailUrl: String? = "https://cdn.example.com/thumb.png",
            content: String = "본문",
            price: Long = 12000,
            genres: List<String> = listOf("RPG", "ACTION"),
        ): String {
            val thumbnail = thumbnailUrl?.let { "\"$it\"" } ?: "null"
            val genreList = genres.joinToString(",") { "\"$it\"" }
            return """{"contentVersion":$contentVersion,"title":"$title","shortDescription":"$shortDescription",""" +
                """"thumbnailUrl":$thumbnail,"content":"$content","price":$price,"genres":[$genreList]}"""
        }

        fun buildBody(version: String, checksum: String = "a".repeat(64)): String =
            """{"version":"$version","fileName":"game.zip","fileSize":1024,"checksum":"$checksum"}"""

        // 응답 JSON에서 문자열 필드 하나를 꺼낸다. 처음 나오는 것을 쓴다.
        fun field(response: HttpResponse<String>, name: String): String =
            Regex(""""$name":"([^"]*)"""").find(response.body())?.groupValues?.get(1)
                ?: throw AssertionError("'$name'이 없다: ${response.body()}")

        fun contentVersion(response: HttpResponse<String>): Long =
            Regex(""""contentVersion":(\d+)""").find(response.body())?.groupValues?.get(1)?.toLong()
                ?: throw AssertionError("contentVersion이 없다: ${response.body()}")

        fun assertProblem(response: HttpResponse<String>, status: Int, code: String) {
            assertEquals(status, response.statusCode(), response.body())
            assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""))
            assertTrue(response.body().contains("\"code\":\"$code\""), response.body())
        }
    }
}
