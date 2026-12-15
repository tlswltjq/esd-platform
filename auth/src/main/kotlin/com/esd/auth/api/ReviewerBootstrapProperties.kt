package com.esd.auth.api

import org.springframework.boot.context.properties.ConfigurationProperties

// 기동할 때 만들 심사자 계정. 환경 변수 REVIEWER_LOGIN_ID, REVIEWER_EMAIL, REVIEWER_PASSWORD로 받는다(application.yml).
// 저장소에 넣지 않는다. 셋 다 비어 있으면 만들지 않는다.
// data class로 두지 않는다. toString()이 비밀번호를 찍지 않게 한다.
@ConfigurationProperties("bootstrap.reviewer")
class ReviewerBootstrapProperties(
    val loginId: String = "",
    val email: String = "",
    val password: String = "",
) {
    // 셋 다 비어 있으면 false, 셋 다 있으면 true다.
    // 일부만 있으면 적다 만 설정이라 예외를 던져 뜨지 않게 한다. 조용히 넘어가면 심사자가 없는 채로 뜬다.
    fun isConfigured(): Boolean {
        val blanks = listOf(loginId, email, password).count { it.isBlank() }
        check(blanks == 0 || blanks == 3) {
            "REVIEWER_LOGIN_ID, REVIEWER_EMAIL, REVIEWER_PASSWORD는 셋 다 적거나 셋 다 비운다."
        }
        return blanks == 0
    }
}
