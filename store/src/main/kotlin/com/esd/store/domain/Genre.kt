package com.esd.store.domain

// 장르의 전체 목록. 코드는 이 이름 그대로다. studio의 Genre와 같은 목록이다.
// 서비스 사이에 코드를 공유하지 않으므로 studio에 장르를 더하면 여기에도 더한다.
enum class Genre {
    ACTION,
    ADVENTURE,
    RPG,
    STRATEGY,
    SIMULATION,
    PUZZLE,
    SPORTS,
    RACING,
    RHYTHM,
    VISUAL_NOVEL,
    ;

    companion object {
        // 모르는 코드면 null이다. 대소문자를 바꿔 주지 않는다.
        fun parse(code: String): Genre? = entries.firstOrNull { it.name == code }
    }
}
