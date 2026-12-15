package com.esd.auth.domain

// 계정의 타입. 계정 하나에 타입 하나이고, 가입할 때 정한 뒤 바꾸지 않는다.
// 한 사람이 구매자와 창작자를 겸하려면 계정을 둘 만든다.
enum class AccountType {
    // 게임을 사고 내려받는 구매자.
    MEMBER,

    // 게임을 올리고 출시하는 창작자.
    CREATOR,
}
