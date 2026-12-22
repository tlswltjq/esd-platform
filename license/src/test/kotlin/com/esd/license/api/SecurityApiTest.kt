package com.esd.license.api

import com.esd.license.MySqlTestConfiguration
import com.esd.license.api.LicenseClient.Companion.assertProblem
import com.esd.license.api.LicenseClient.Companion.memberToken
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 인증과 권한의 거절. 뼈대에는 업무 경로가 없어서 health 말고는 모두 막힌다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityApiTest(
    @param:LocalServerPort private val port: Int,
) {
    private val license = LicenseClient(port)

    @Test
    @DisplayName("내부 토큰이 없거나 틀리면 401 LICENSE-001이다")
    fun rejectsMissingOrWrongToken() {
        assertProblem(license.get("/library", token = null), 401, "LICENSE-001")
        assertProblem(license.get("/library", token = "not-a-token"), 401, "LICENSE-001")
        assertProblem(license.get("/library", token = InternalTokens.sign(audience = listOf("order"))), 401, "LICENSE-001")
    }

    @Test
    @DisplayName("규칙에 적지 않은 경로는 토큰이 맞아도 403 LICENSE-002다")
    fun deniesPathsWithoutRule() {
        assertProblem(license.get("/anything", token = memberToken()), 403, "LICENSE-002")
        assertProblem(license.get("/actuator/env", token = memberToken()), 403, "LICENSE-002")
    }
}
