package com.esd.studio.api

import com.esd.outbox.OutboxStore
import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.storage.ReleaseRequestJpaRepository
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

// catalog가 떠 있지 않을 때를 본다. 가짜 catalog를 세우지 않아, 테스트 기본 주소(아무도 듣지 않는 포트)를 호출한다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeReviewConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogUnreachableApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val releaseRequestJpaRepository: ReleaseRequestJpaRepository,
    @param:Autowired private val outboxStore: OutboxStore,
) {
    private val studio = StudioClient(port)

    @Test
    @DisplayName("catalog에 닿지 못해도 출시 요청은 REQUESTED로 저장되고 201이다. outbox에 남아 다시 시도할 시각을 기다린다")
    fun requestsWhenCatalogIsDown() {
        val projectId = studio.createProject("catalog-down-1")
        studio.makeReady(projectId)
        val reviewRequestId = field(studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}"""), "id")
        val approval = """{"reviewRequestId":"$reviewRequestId","status":"APPROVED","decidedAt":"2026-12-16T01:02:03Z","rejectionReason":null}"""
        assertEquals(200, studio.post("/internal/review-results", approval, InternalTokens.signService()).statusCode())

        val response = studio.post("/projects/$projectId/release-requests", """{"contentVersion":3}""")

        assertEquals(201, response.statusCode(), response.body())
        assertEquals("REQUESTED", field(response, "status"))
        assertEquals("REQUESTED", releaseRequestJpaRepository.findAll().single { it.projectId == projectId }.status)
        val row = outboxStore.findByKey(projectId).single { it.type == "RELEASE_REQUEST" }
        assertEquals(1, row.attempts)
        assertNull(row.publishedAt)
        assertNull(row.failedAt)
        // 행 잠금이 풀려 있다. 프로젝트 조회에 출시 요청이 REQUESTED로 보인다.
        val project = studio.get("/projects/$projectId")
        assertEquals(200, project.statusCode(), project.body())
        assertTrue(project.body().contains("\"releaseRequest\":{\"id\":\"${field(response, "id")}\",\"status\":\"REQUESTED\""), project.body())
    }
}
