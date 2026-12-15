package com.esd.studio.domain

// 장르 목록을 DB의 한 칸에 적는 모양. 코드를 쉼표로 잇는다. 예: "ACTION,RPG". 없으면 빈 문자열이다.
internal object GenreCodes {
    fun join(genres: List<Genre>): String = genres.joinToString(",") { it.name }

    fun split(codes: String): List<Genre> =
        if (codes.isEmpty()) emptyList() else codes.split(",").map { Genre.valueOf(it) }
}
