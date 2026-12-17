package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.CREATOR_B
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.creatorToken
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.memberToken
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄우고 HTTP로 프로젝트를 만들고 읽는다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProjectApiTest(
    @param:LocalServerPort private val port: Int,
) {
    private val studio = StudioClient(port)

    @Test
    @DisplayName("창작자가 상품 코드와 제목으로 프로젝트를 만든다. 버전 1이고 나머지는 비어 있다")
    fun createsProject() {
        val response = studio.post("/projects", """{"productCode":"create-1","title":"  내 게임  "}""")

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertTrue(id.matches(Regex("^prj_[0-9a-f]{32}$")), id)
        assertEquals(
            """{"id":"$id","productCode":"create-1","contentVersion":1,"title":"내 게임","shortDescription":"",""" +
                """"thumbnailUrl":null,"videoUrl":null,"content":"","price":0,"genres":[],"currentBuild":null,"reviewRequest":null,"releaseRequest":null}""",
            response.body(),
        )
    }

    @Test
    @DisplayName("내부 토큰이 없거나 확인에 실패하면 401이고 프로젝트는 생기지 않는다")
    fun rejectsUnauthenticated() {
        val body = """{"productCode":"unauth-1","title":"제목"}"""
        val responses = listOf(
            studio.post("/projects", body, token = null),
            studio.post("/projects", body, token = "not-a-jwt"),
            studio.post("/projects", body, token = InternalTokens.sign(key = InternalTokens.UNKNOWN_KEY)),
            studio.post("/projects", body, token = InternalTokens.sign(expiresAt = Instant.now().minusSeconds(30))),
            // auth에게 간 토큰을 studio에 다시 쓰지 못한다.
            studio.post("/projects", body, token = InternalTokens.sign(audience = listOf("auth"))),
            studio.post("/projects", body, token = InternalTokens.sign(accountType = null)),
        )

        responses.forEach { assertProblem(it, 401, "STUDIO-001") }
        // 같은 코드로 다시 만들 수 있다. 앞의 요청들이 아무것도 만들지 않았다.
        assertEquals(201, studio.post("/projects", body).statusCode())
    }

    @Test
    @DisplayName("MEMBER 계정은 어느 경로도 쓰지 못한다 (403)")
    fun rejectsMember() {
        val projectId = studio.createProject("member-1")
        val member = memberToken()

        val responses = listOf(
            studio.post("/projects", """{"productCode":"member-2","title":"제목"}""", member),
            studio.get("/projects", member),
            studio.get("/projects/$projectId", member),
            studio.put("/projects/$projectId/store-page", StudioClient.storePageBody(1), member),
            studio.post("/projects/$projectId/builds", StudioClient.buildBody("1.0.0"), member),
            studio.post("/projects/$projectId/review-requests", """{"contentVersion":1}""", member),
        )

        responses.forEach { assertProblem(it, 403, "STUDIO-002") }
    }

    @Test
    @DisplayName("규칙에 적지 않은 경로는 아무도 쓰지 못한다. 토큰이 없으면 401, 창작자라도 403이다")
    fun deniesPathsWithoutRule() {
        assertProblem(studio.get("/nope", token = null), 401, "STUDIO-001")
        assertProblem(studio.get("/nope"), 403, "STUDIO-002")
        assertProblem(studio.post("/internal/review-results", "{}"), 403, "STUDIO-002")
    }

    @Test
    @DisplayName("Security가 거절한 응답은 세션 쿠키나 로그인 안내를 싣지 않고, health는 틀린 토큰을 받지 않는다")
    fun securityRejectionsAreStateless() {
        val response = studio.get("/projects", token = null)

        assertProblem(response, 401, "STUDIO-001")
        assertTrue(response.body().contains("\"traceId\":\""), response.body())
        assertTrue(response.headers().firstValue("Set-Cookie").isEmpty)
        assertTrue(response.headers().firstValue("WWW-Authenticate").isEmpty)
        assertEquals(200, studio.get("/actuator/health", token = null).statusCode())
        assertProblem(studio.get("/actuator/health", token = "not-a-jwt"), 401, "STUDIO-001")
    }

    @Test
    @DisplayName("상품 코드나 제목이 규칙에 맞지 않으면 400이다")
    fun rejectsInvalidInput() {
        assertProblem(studio.post("/projects", """{"productCode":"bad code","title":"제목"}"""), 400, "STUDIO-005")
        assertProblem(studio.post("/projects", """{"productCode":"","title":"제목"}"""), 400, "STUDIO-005")
        assertProblem(studio.post("/projects", """{"productCode":"title-1","title":"  "}"""), 400, "STUDIO-007")
        assertProblem(studio.post("/projects", """{"productCode":"title-2","title":"${"a".repeat(201)}"}"""), 400, "STUDIO-007")
        // 빠진 필드와 깨진 JSON은 Spring이 거절한다.
        assertProblem(studio.post("/projects", """{"productCode":"title-3"}"""), 400, "STUDIO-900")
        assertProblem(studio.post("/projects", """{"productCode":"""), 400, "STUDIO-900")
    }

    @Test
    @DisplayName("이미 쓰이는 상품 코드로는 만들지 못한다. 다른 창작자의 코드여도 같다 (409)")
    fun rejectsDuplicateProductCode() {
        studio.createProject("dup-1")

        assertProblem(studio.post("/projects", """{"productCode":"dup-1","title":"제목"}"""), 409, "STUDIO-006")
        assertProblem(studio.post("/projects", """{"productCode":"dup-1","title":"제목"}""", creatorToken(CREATOR_B)), 409, "STUDIO-006")
        // 대소문자를 구분한다.
        assertEquals(201, studio.post("/projects", """{"productCode":"DUP-1","title":"제목"}""").statusCode())
    }

    @Test
    @DisplayName("같은 상품 코드로 동시에 만들면 하나만 성공하고 나머지는 409다")
    fun createsOnlyOneUnderConcurrency() {
        val requests = 8
        val pool = Executors.newFixedThreadPool(requests)
        val start = CountDownLatch(1)
        val responses = try {
            val futures = (1..requests).map {
                pool.submit(Callable {
                    start.await()
                    studio.post("/projects", """{"productCode":"race-1","title":"제목"}""")
                })
            }
            start.countDown()
            futures.map { it.get() }
        } finally {
            pool.shutdownNow()
        }

        assertEquals(1, responses.count { it.statusCode() == 201 }, responses.map { it.statusCode() }.toString())
        responses.filter { it.statusCode() != 201 }.forEach { assertProblem(it, 409, "STUDIO-006") }
    }

    @Test
    @DisplayName("내 프로젝트를 id로 읽는다")
    fun readsOwnProject() {
        val projectId = studio.createProject("read-1")

        val response = studio.get("/projects/$projectId")

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(projectId, field(response, "id"))
        assertEquals("read-1", field(response, "productCode"))
    }

    @Test
    @DisplayName("남의 프로젝트는 읽지도 고치지도 못한다 (403). 내용은 응답에 실리지 않는다")
    fun rejectsOtherCreator() {
        val projectId = studio.createProject("owner-1")
        val other = creatorToken(CREATOR_B)

        val responses = listOf(
            studio.get("/projects/$projectId", other),
            studio.put("/projects/$projectId/store-page", StudioClient.storePageBody(1), other),
            studio.post("/projects/$projectId/builds", StudioClient.buildBody("1.0.0"), other),
            studio.post("/projects/$projectId/review-requests", """{"contentVersion":1}""", other),
        )

        responses.forEach {
            assertProblem(it, 403, "STUDIO-004")
            assertFalse(it.body().contains("owner-1"), it.body())
        }
        // 아무것도 바뀌지 않았다.
        assertEquals(1, StudioClient.contentVersion(studio.get("/projects/$projectId")))
    }

    @Test
    @DisplayName("없는 프로젝트와 모양이 틀린 id는 404다")
    fun answersNotFound() {
        listOf("prj_00000000000000000000000000000000", "1", "prj_XYZ", "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa").forEach { id ->
            assertProblem(studio.get("/projects/$id"), 404, "STUDIO-003")
            assertProblem(studio.put("/projects/$id/store-page", StudioClient.storePageBody(1)), 404, "STUDIO-003")
            assertProblem(studio.post("/projects/$id/builds", StudioClient.buildBody("1.0.0")), 404, "STUDIO-003")
            assertProblem(studio.post("/projects/$id/review-requests", """{"contentVersion":1}"""), 404, "STUDIO-003")
        }
    }

    @Test
    @DisplayName("목록은 내 프로젝트만 최근에 만든 순으로 한 쪽씩 돌려준다")
    fun listsOwnProjects() {
        // 다른 테스트와 섞이지 않게 이 테스트만 쓰는 계정으로 만든다.
        val me = creatorToken("usr_cccccccccccccccccccccccccccccccc")
        val first = studio.createProject("list-1", me)
        val second = studio.createProject("list-2", me)
        val third = studio.createProject("list-3", me)
        studio.createProject("list-other", creatorToken("usr_dddddddddddddddddddddddddddddddd"))

        val page0 = studio.get("/projects?page=0&size=2", me)
        val page1 = studio.get("/projects?page=1&size=2", me)

        assertEquals(200, page0.statusCode(), page0.body())
        assertEquals(
            """{"items":[{"id":"$third","productCode":"list-3","title":"list-3 제목","contentVersion":1},""" +
                """{"id":"$second","productCode":"list-2","title":"list-2 제목","contentVersion":1}],"page":0,"size":2,"total":3}""",
            page0.body(),
        )
        assertEquals(
            """{"items":[{"id":"$first","productCode":"list-1","title":"list-1 제목","contentVersion":1}],"page":1,"size":2,"total":3}""",
            page1.body(),
        )
        // page와 size를 주지 않으면 0과 20이다.
        assertTrue(studio.get("/projects", me).body().endsWith(""""page":0,"size":20,"total":3}"""))
    }

    @Test
    @DisplayName("프로젝트가 없는 창작자의 목록은 비어 있다")
    fun listsNothingForNewCreator() {
        val response = studio.get("/projects", creatorToken("usr_eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"))

        assertEquals("""{"items":[],"page":0,"size":20,"total":0}""", response.body())
    }

    @Test
    @DisplayName("목록의 page나 size가 범위를 벗어나면 400이다")
    fun rejectsInvalidPage() {
        listOf("page=-1", "size=0", "size=101", "page=10001").forEach { query ->
            assertProblem(studio.get("/projects?$query"), 400, "STUDIO-018")
        }
        // 숫자가 아닌 값은 Spring이 거절한다.
        assertProblem(studio.get("/projects?page=abc"), 400, "STUDIO-900")
    }
}
