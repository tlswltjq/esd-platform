package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.buildBody
import com.esd.studio.api.StudioClient.Companion.contentVersion
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄우고 HTTP로 스토어 페이지를 고치고 빌드를 올린다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StorePageApiTest(
    @param:LocalServerPort private val port: Int,
) {
    private val studio = StudioClient(port)

    @Test
    @DisplayName("스토어 페이지를 고치면 버전이 1 오르고, 다시 읽어도 고친 내용이다")
    fun updatesStorePage() {
        val projectId = studio.createProject("page-1")

        val response = studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 1))

        assertEquals(200, response.statusCode(), response.body())
        val expected = """{"id":"$projectId","productCode":"page-1","contentVersion":2,"title":"내 게임","shortDescription":"짧은 소개",""" +
            """"thumbnailUrl":"https://cdn.example.com/thumb.png","videoUrl":null,"content":"본문","price":12000,""" +
            // 장르는 코드 순으로 정렬된다.
            """"genres":["ACTION","RPG"],"currentBuild":null,"reviewRequest":null,"releaseRequest":null}"""
        assertEquals(expected, response.body())
        assertEquals(expected, studio.get("/projects/$projectId").body())
    }

    @Test
    @DisplayName("같은 내용으로 다시 고치면 버전이 오르지 않는다. 장르의 순서만 달라도 같은 내용이다")
    fun keepsVersionWhenNothingChanged() {
        val projectId = studio.createProject("page-2")
        studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 1, genres = listOf("RPG", "ACTION")))

        val again = studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 2, genres = listOf("ACTION", "RPG")))

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(2, contentVersion(again))
    }

    @Test
    @DisplayName("내가 본 버전이 지금 버전과 다르면 409이고 내용은 바뀌지 않는다")
    fun rejectsStaleVersion() {
        val projectId = studio.createProject("page-3")
        studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 1, title = "먼저 고친 제목"))

        // 버전 1을 본 다른 화면이 뒤늦게 저장한다.
        val stale = studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 1, title = "뒤늦은 제목"))
        val future = studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 3, title = "앞선 제목"))

        assertProblem(stale, 409, "STUDIO-013")
        assertProblem(future, 409, "STUDIO-013")
        val current = studio.get("/projects/$projectId")
        assertEquals("먼저 고친 제목", field(current, "title"))
        assertEquals(2, contentVersion(current))
    }

    @Test
    @DisplayName("같은 버전을 본 두 요청이 동시에 고치면 하나만 성공한다")
    fun letsOnlyOneConcurrentUpdateWin() {
        val projectId = studio.createProject("page-race")
        val requests = 8
        val pool = Executors.newFixedThreadPool(requests)
        val start = CountDownLatch(1)
        val responses = try {
            val futures = (1..requests).map { n ->
                pool.submit(Callable {
                    start.await()
                    studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 1, title = "제목 $n"))
                })
            }
            start.countDown()
            futures.map { it.get() }
        } finally {
            pool.shutdownNow()
        }

        assertEquals(1, responses.count { it.statusCode() == 200 }, responses.map { it.statusCode() }.toString())
        responses.filter { it.statusCode() != 200 }.forEach { assertProblem(it, 409, "STUDIO-013") }
        assertEquals(2, contentVersion(studio.get("/projects/$projectId")))
    }

    @Test
    @DisplayName("규칙에 맞지 않는 내용은 400이고 버전은 그대로다")
    fun rejectsInvalidStorePage() {
        val projectId = studio.createProject("page-4")
        val path = "/projects/$projectId/store-page"

        assertProblem(studio.put(path, storePageBody(1, title = " ")), 400, "STUDIO-007")
        assertProblem(studio.put(path, storePageBody(1, shortDescription = "a".repeat(501))), 400, "STUDIO-008")
        assertProblem(studio.put(path, storePageBody(1, content = "a".repeat(100_001))), 400, "STUDIO-009")
        assertProblem(studio.put(path, storePageBody(1, price = -1)), 400, "STUDIO-010")
        assertProblem(studio.put(path, storePageBody(1, thumbnailUrl = "ftp://example.com/a.png")), 400, "STUDIO-011")
        assertProblem(studio.put(path, storePageBody(1, genres = listOf("UNKNOWN"))), 400, "STUDIO-012")
        assertProblem(studio.put(path, storePageBody(1, genres = listOf("ACTION", "RPG", "PUZZLE", "RACING"))), 400, "STUDIO-012")
        // 빠진 필드는 Spring이 거절한다.
        assertProblem(studio.put(path, """{"contentVersion":1,"title":"제목"}"""), 400, "STUDIO-900")

        assertEquals(1, contentVersion(studio.get("/projects/$projectId")))
    }

    @Test
    @DisplayName("소개, 본문, 썸네일, 장르를 비운 채로도 저장할 수 있다 (작성 중인 상태)")
    fun savesDraft() {
        val projectId = studio.createProject("page-5")

        val response = studio.put(
            "/projects/$projectId/store-page",
            storePageBody(1, shortDescription = "", thumbnailUrl = null, content = "", price = 0, genres = emptyList()),
        )

        assertEquals(200, response.statusCode(), response.body())
        assertTrue(response.body().contains(""""thumbnailUrl":null"""), response.body())
    }

    @Test
    @DisplayName("빌드를 올리면 현재 빌드가 되고 버전이 1 오른다")
    fun registersBuild() {
        val projectId = studio.createProject("build-1")

        val first = studio.post("/projects/$projectId/builds", buildBody("1.0.0"))
        val second = studio.post("/projects/$projectId/builds", buildBody("1.0.1", checksum = "B".repeat(64)))

        assertEquals(201, first.statusCode(), first.body())
        assertEquals(2, contentVersion(first))
        assertTrue(first.body().contains(""""version":"1.0.0","fileName":"game.zip","fileSize":1024,"checksum":"${"a".repeat(64)}"}"""), first.body())
        assertEquals(201, second.statusCode(), second.body())
        assertEquals(3, contentVersion(second))
        // 나중에 올린 빌드가 현재 빌드다. 체크섬은 소문자로 저장된다.
        val current = studio.get("/projects/$projectId").body()
        assertTrue(current.contains(""""version":"1.0.1","fileName":"game.zip","fileSize":1024,"checksum":"${"b".repeat(64)}"}"""), current)
    }

    @Test
    @DisplayName("같은 프로젝트에 같은 빌드 버전은 한 번만 올릴 수 있다 (409). 다른 프로젝트에는 올릴 수 있다")
    fun rejectsDuplicateBuildVersion() {
        val projectId = studio.createProject("build-2")
        val otherProjectId = studio.createProject("build-3")
        studio.post("/projects/$projectId/builds", buildBody("1.0.0"))

        assertProblem(studio.post("/projects/$projectId/builds", buildBody("1.0.0")), 409, "STUDIO-015")
        assertEquals(2, contentVersion(studio.get("/projects/$projectId")))
        assertEquals(201, studio.post("/projects/$otherProjectId/builds", buildBody("1.0.0")).statusCode())
    }

    @Test
    @DisplayName("규칙에 맞지 않는 빌드 기록은 400이다")
    fun rejectsInvalidBuild() {
        val projectId = studio.createProject("build-4")
        val path = "/projects/$projectId/builds"

        assertProblem(studio.post(path, buildBody(" ")), 400, "STUDIO-014")
        assertProblem(studio.post(path, buildBody("1.0.0", checksum = "abc")), 400, "STUDIO-014")
        assertProblem(studio.post(path, """{"version":"1.0.0","fileName":"game.zip","fileSize":0,"checksum":"${"a".repeat(64)}"}"""), 400, "STUDIO-014")
        assertEquals(1, contentVersion(studio.get("/projects/$projectId")))
    }
}
