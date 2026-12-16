package com.esd.auth

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration

// Security를 넣으면 Spring Boot가 기본 사용자(user)와 무작위 비밀번호를 만들어 로그에 찍는다.
// auth의 계정은 자기 테이블과 로그인 API로 다룬다. Security의 사용자 저장소는 쓰지 않으므로 만들지 않게 뺀다.
@SpringBootApplication(exclude = [UserDetailsServiceAutoConfiguration::class])
class AuthApplication

fun main(args: Array<String>) {
    runApplication<AuthApplication>(*args)
}
