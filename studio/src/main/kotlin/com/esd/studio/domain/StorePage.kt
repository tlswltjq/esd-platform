package com.esd.studio.domain

// 요청으로 들어온, 아직 검증하지 않은 스토어 페이지.
data class StorePageInput(
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    val price: Long,
    val genres: List<String>,
)

// 스토어 페이지에 보이는 내용. 검증을 거친 값이다(StorePageValidator).
data class StorePage(
    val title: String,
    val shortDescription: String,
    // 주소 문자열만 받는다. 파일 업로드는 아직 없다(이슈 #308).
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    // 원(KRW) 단위의 정수.
    val price: Long,
    // 중복 없이 코드 순으로 정렬한 값. 순서만 다른 입력을 같은 내용으로 본다.
    val genres: List<Genre>,
)
