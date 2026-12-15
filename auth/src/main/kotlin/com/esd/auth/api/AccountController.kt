package com.esd.auth.api

import com.esd.auth.domain.AccountService
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 요청을 받아 Business에 넘기고 응답을 만든다.
@RestController
class AccountController(
    private val accountService: AccountService,
) {
    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    fun signup(@RequestBody request: SignupRequest): SignupResponse {
        val accountId = accountService.register(request.loginId, request.type, request.email, request.password)
        return SignupResponse(id = accountId.value)
    }

    // 로그인한 계정 자신의 정보. 누구의 요청인지는 게이트웨이가 서명한 내부 토큰에서 읽는다(AuthenticatedAccountResolver).
    @GetMapping("/accounts/me")
    fun me(caller: AuthenticatedAccount): AccountResponse {
        val profile = accountService.profile(caller.accountId)
        return AccountResponse(
            id = profile.accountId.value,
            loginId = profile.loginId,
            type = profile.type.name,
            email = profile.email,
        )
    }
}
