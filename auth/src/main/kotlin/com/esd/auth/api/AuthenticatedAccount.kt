package com.esd.auth.api

import com.esd.auth.domain.AccountId

// 게이트웨이가 확인해 준, 이 요청을 보낸 계정. InternalTokenAuthenticationFilter가 내부 토큰을 확인해 Security에 넣어 두고,
// 컨트롤러는 @AuthenticationPrincipal로 받는다. 확인에 실패하면 컨트롤러는 불리지 않는다.
data class AuthenticatedAccount(
    val accountId: AccountId,
)
