package com.esd.auth.application

import com.esd.auth.domain.ActiveTokenFinder
import com.esd.auth.domain.ActiveToken
import org.springframework.stereotype.Service

// Business 레이어. 액세스 토큰이 유효한지 판정한다. 토큰은 auth의 DB에만 있어서 auth만 판정할 수 있다.
// 읽기 두 번(토큰, 계정의 타입)이고 쓰기가 없어 트랜잭션을 열지 않는다.
@Service
class IntrospectToken(
    private val activeTokenFinder: ActiveTokenFinder,
) {
    fun execute(token: String): ActiveToken? = activeTokenFinder.findActive(token)
}
