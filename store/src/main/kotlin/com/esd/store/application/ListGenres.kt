package com.esd.store.application

import com.esd.store.domain.Genre
import org.springframework.stereotype.Service

// Business 레이어. 검색에 쓸 수 있는 장르의 전체 목록을 답한다.
@Service
class ListGenres {
    fun execute(): List<Genre> = Genre.entries
}
