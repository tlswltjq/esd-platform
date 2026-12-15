package com.esd.auth.api

import com.fasterxml.jackson.annotation.JsonInclude
import java.time.Instant

// 유효하지 않으면 active만 싣는다. 없는 토큰인지 만료된 토큰인지는 알려 주지 않는다.
@JsonInclude(JsonInclude.Include.NON_NULL)
data class IntrospectResponse(
    val active: Boolean,
    val accountId: String? = null,
    val accountType: String? = null,
    val expiresAt: Instant? = null,
)
