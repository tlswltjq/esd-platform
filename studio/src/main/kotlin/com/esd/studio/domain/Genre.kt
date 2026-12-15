package com.esd.studio.domain

// 고를 수 있는 장르의 전체 목록. 코드는 이 이름 그대로다.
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
        // 프로젝트 하나가 고를 수 있는 장르 수의 상한.
        const val MAX_PER_PROJECT = 3

        // 모르는 코드면 null이다. 대소문자를 바꿔 주지 않는다.
        fun parse(code: String): Genre? = entries.firstOrNull { it.name == code }
    }
}
