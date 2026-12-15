package com.esd.studio.api

import com.esd.studio.domain.AccountId

// 게이트웨이가 확인해 준, 이 요청을 보낸 창작자 계정. 컨트롤러 메서드가 이 타입의 파라미터를 받으면
// AuthenticatedCreatorResolver가 내부 토큰을 확인해 채운다. 확인에 실패하거나 창작자가 아니면 컨트롤러는 불리지 않는다.
data class AuthenticatedCreator(
    val accountId: AccountId,
)
