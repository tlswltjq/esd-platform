package com.esd.catalog.domain

import org.springframework.stereotype.Component

// Implement 레이어. studio가 발행한 출시 요청이 저장할 수 있는 모양인지 본다. DB를 쓰지 않는다.
// 내용의 규칙(제목 길이, 장르 등)은 studio가 확인했다. 여기서는 catalog가 키로 쓰는 값만 본다.
@Component
class ReleaseValidator {
    // 확인한 출시 요청을 돌려준다. 받을 수 없는 요청이면 null이다.
    //   값이 빠졌다(null), 출시 요청 id를 읽을 수 없다, 스냅샷의 id나 값이 규칙에 맞지 않는다.
    fun validate(rawReleaseRequestId: String?, snapshot: ReleaseSnapshot?): ReleaseRequest? {
        val releaseId = ReleaseId.parse(rawReleaseRequestId) ?: return null
        if (snapshot == null) {
            return null
        }
        val valid = PROJECT_ID.matches(snapshot.projectId) &&
            ACCOUNT_ID.matches(snapshot.ownerId) &&
            snapshot.contentVersion >= 1 &&
            snapshot.productCode.length in 1..MAX_PRODUCT_CODE_LENGTH &&
            snapshot.title.length in 1..MAX_TITLE_LENGTH
        return if (valid) ReleaseRequest(releaseId, snapshot) else null
    }

    companion object {
        private val PROJECT_ID = Regex("^prj_[0-9a-f]{32}$")
        private val ACCOUNT_ID = Regex("^usr_[0-9a-f]{32}$")

        // product 테이블의 컬럼 길이와 같다. studio의 규칙과도 같다.
        const val MAX_PRODUCT_CODE_LENGTH = 50
        const val MAX_TITLE_LENGTH = 200
    }
}
