package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.field
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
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
) {
    private val studio = StudioClient(port)

    @Test
    @DisplayName("즉시 발행에 실패한 심사 요청을 창작자가 다시 요청하지 않아도 scheduler가 발행한다")
    fun deliversOnSchedule() {
        val projectId = studio.createProject("review-schedule-1")
        studio.makeReady(projectId)
        FakeReview.reset()
        FakeReview.failPublish = true
        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")

        FakeReview.failPublish = false
        val deadline = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < deadline && FakeReview.receivedFor(id).isEmpty()) {
            Thread.sleep(100)
        }

        assertEquals(1, FakeReview.receivedFor(id).size)
        FakeReview.reset()
    }
}
