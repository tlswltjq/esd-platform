package com.esd.auth.domain

// 계정의 타입. 계정 하나에 타입 하나이고, 만들 때 정한 뒤 바꾸지 않는다.
// 한 사람이 구매자와 창작자를 겸하려면 계정을 둘 만든다.
enum class AccountType(
    // 가입 API로 누구나 고를 수 있는 타입인가.
    val openToSignup: Boolean,
) {
    // 게임을 사고 내려받는 구매자.
    MEMBER(openToSignup = true),

    // 게임을 올리고 출시하는 창작자.
    CREATOR(openToSignup = true),

    // 창작자가 요청한 심사를 승인하거나 반려하는 심사자. 가입으로는 만들 수 없다.
    REVIEWER(openToSignup = false),
}
