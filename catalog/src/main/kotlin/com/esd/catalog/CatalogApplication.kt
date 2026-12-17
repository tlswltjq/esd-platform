package com.esd.catalog

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration

// Security를 넣으면 Spring Boot가 기본 사용자(user)와 무작위 비밀번호를 만들어 로그에 찍는다.
// 아이디와 비밀번호로 들어오는 사용자가 없는 서비스라 만들지 않게 뺀다.
@SpringBootApplication(exclude = [UserDetailsServiceAutoConfiguration::class])
class CatalogApplication

fun main(args: Array<String>) {
    runApplication<CatalogApplication>(*args)
}
