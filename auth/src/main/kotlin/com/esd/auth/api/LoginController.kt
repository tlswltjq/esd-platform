package com.esd.auth.api

import com.esd.auth.application.Login
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 로그인 요청을 받아 Business에 넘기고 토큰을 돌려준다.
@RestController
class LoginController(
    private val login: Login,
) {
    @PostMapping("/login")
    fun login(@RequestBody request: LoginRequest): LoginResponse {
        val token = login.execute(request.loginId, request.password)
        return LoginResponse(accessToken = token.value, expiresIn = token.expiresInSeconds)
    }
}
