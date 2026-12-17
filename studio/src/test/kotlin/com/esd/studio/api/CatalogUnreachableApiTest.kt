package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.storage.ReleaseRequestRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// catalog가 떠 있지 않을 때를 본다. 가짜 catalog를 세우지 않아 테스트 기본 주소(아무도 듣지 않는 포트)를 호출한다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeReviewConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogUnreachableApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val releaseRequestRepository: ReleaseRequestRepository,
) {
    private val studio = StudioClient(port)

    @Test
    @DisplayName("catalog에 연결하지 못하면 502이고 출시 요청은 저장되지 않는다. 프로젝트는 그대로 쓸 수 있다")
    fun failsWhenCatalogIsDown() {
        FakeReview.reset()
        val projectId = studio.createProject("catalog-down-1")
        studio.makeReady(projectId)
        val review = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, review.statusCode(), review.body())
        val result = """{"reviewRequestId":"${field(review, "id")}","status":"APPROVED","decidedAt":"2026-12-16T01:02:03Z","rejectionReason":null}"""
        assertEquals(200, studio.post("/internal/review-results", result, InternalTokens.signService()).statusCode())

        val response = studio.post("/projects/$projectId/release-requests", """{"contentVersion":3}""")

        assertProblem(response, 502, "STUDIO-024")
        assertEquals(0, releaseRequestRepository.findAll().count { it.projectId == projectId })
        // 행 잠금이 풀려 있고 버전도 그대로다.
        assertEquals(200, studio.put("/projects/$projectId/store-page", StudioClient.storePageBody(contentVersion = 3)).statusCode())
    }
}
