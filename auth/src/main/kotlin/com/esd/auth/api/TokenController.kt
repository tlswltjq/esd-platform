package com.esd.auth.api

import com.esd.auth.application.IntrospectToken
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 게이트웨이가 액세스 토큰이 유효한지 물을 때 부른다. 밖에 여는 API가 아니다.
// 게이트웨이는 이 경로를 라우팅 목록에 넣지 않는다.
@RestController
class TokenController(
    private val introspectToken: IntrospectToken,
) {
    // 유효하지 않은 토큰도 200으로 답한다. 묻는 쪽에게 "유효하지 않다"는 오류가 아니라 정상적인 답이다.
    // 토큰은 주소가 아니라 본문으로 받는다. 주소는 접근 로그에 남는다.
    @PostMapping("/tokens/introspect")
    fun introspect(@RequestBody request: IntrospectRequest): IntrospectResponse {
        val active = introspectToken.execute(request.token) ?: return IntrospectResponse(active = false)
        return IntrospectResponse(
            active = true,
            accountId = active.accountId.value,
            accountType = active.accountType.name,
            expiresAt = active.expiresAt,
        )
    }
}
