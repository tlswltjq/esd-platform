package com.esd.review.application

import com.esd.review.domain.PageValidator
import com.esd.review.domain.ReviewPage
import com.esd.review.domain.ReviewReader
import org.springframework.stereotype.Service

// Business 레이어. 판정을 기다리는 심사를 먼저 요청한 것부터 한 쪽씩 읽는다.
// 읽기 한 번이라 트랜잭션을 열지 않는다.
@Service
class ListPendingReviews(
    private val pageValidator: PageValidator,
    private val reviewReader: ReviewReader,
) {
    fun execute(page: Int, size: Int): ReviewPage {
        val query = pageValidator.validate(page, size)
        return reviewReader.findPendingPage(query)
    }
}
