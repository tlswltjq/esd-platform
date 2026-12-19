package com.esd.studio.api

import com.esd.outbox.OutboxStore
import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.storage.ReviewRequestJpaRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// review가 떠 있지 않을 때를 본다. 가짜 review를 세우지 않아, 테스트 기본 주소(아무도 듣지 않는 포트)를 부른다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewUnreachableApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewRequestJpaRepository: ReviewRequestJpaRepository,
    @param:Autowired private val outboxStore: OutboxStore,
) {
    private val studio = StudioClient(port)

    @Test
    @DisplayName("review에 닿지 못해도 심사 요청은 저장되고 201이다. outbox에 남아 다시 시도할 시각을 기다린다")
    fun requestsWhenReviewIsDown() {
        val projectId = studio.createProject("review-down-1")
        studio.makeReady(projectId)

        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(201, response.statusCode(), response.body())
        assertEquals(1, reviewRequestJpaRepository.findAll().count { it.projectId == projectId })
        val row = outboxStore.findByKey(projectId).single()
        assertEquals(1, row.attempts)
        assertNull(row.publishedAt)
        assertNull(row.failedAt)
        // 행 잠금이 풀려 있다. 프로젝트를 읽을 수 있고 심사 요청이 보인다.
        val project = studio.get("/projects/$projectId")
        assertEquals(200, project.statusCode(), project.body())
        assertTrue(project.body().contains("\"status\":\"REQUESTED\""), project.body())
    }
}
