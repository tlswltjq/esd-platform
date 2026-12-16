package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.storage.ReviewRequestRepository
import org.junit.jupiter.api.Assertions.assertEquals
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
    @param:Autowired private val reviewRequestRepository: ReviewRequestRepository,
) {
    private val studio = StudioClient(port)

    @Test
    @DisplayName("review에 닿지 못하면 502이고 심사 요청은 저장되지 않는다. 프로젝트는 그대로 쓸 수 있다")
    fun failsWhenReviewIsDown() {
        val projectId = studio.createProject("review-down-1")
        studio.makeReady(projectId)

        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertProblem(response, 502, "STUDIO-019")
        assertEquals(0, reviewRequestRepository.findAll().count { it.projectId == projectId })
        // 행 잠금이 풀려 있고 버전도 그대로다.
        assertEquals(200, studio.put("/projects/$projectId/store-page", StudioClient.storePageBody(contentVersion = 3)).statusCode())
    }
}
