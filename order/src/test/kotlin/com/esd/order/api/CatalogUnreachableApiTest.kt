package com.esd.order.api

import com.esd.order.PostgresTestConfiguration
import com.esd.order.api.OrderClient.Companion.assertProblem
import com.esd.order.storage.OrderJpaRepository
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// catalog가 떠 있지 않을 때를 본다. 가짜 catalog를 세우지 않아, 테스트 기본 주소(아무도 듣지 않는 포트)를 호출한다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogUnreachableApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val orderJpaRepository: OrderJpaRepository,
) {
    private val order = OrderClient(port)

    @Test
    @DisplayName("catalog에 닿지 못하면 502이고 주문은 저장되지 않는다")
    fun failsWhenCatalogIsDown() {
        val requestId = UUID.randomUUID().toString()

        val response = order.createOrder("catalog-down-1", requestId = requestId)

        assertProblem(response, 502, "ORDER-008")
        assertEquals(0, orderJpaRepository.findAll().count { it.requestId == requestId })
    }
}
