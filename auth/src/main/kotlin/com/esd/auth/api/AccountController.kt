package com.esd.auth.api

import com.esd.auth.domain.AccountService
import org.springframework.http.HttpStatus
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
        val accountId = accountService.register(request.email, request.password)
        return SignupResponse(id = accountId.value)
    }
}
