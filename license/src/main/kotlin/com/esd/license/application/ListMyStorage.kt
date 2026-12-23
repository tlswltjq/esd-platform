package com.esd.license.application

import com.esd.license.domain.AccountId
import com.esd.license.domain.PageValidator
import com.esd.license.domain.StoragePage
import com.esd.license.domain.StorageReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 구매자의 보관함을 최근 순으로 한 페이지 읽는다.
@Service
class ListMyStorage(
    private val pageValidator: PageValidator,
    private val storageReader: StorageReader,
) {
    // 조회가 여럿이다(목록, 전체 수, 이미 등록한 게임). 읽기 전용 트랜잭션으로 묶어 모두 같은 시점의 값을 본다(REPEATABLE READ).
    // 묶지 않으면 그 사이에 등록된 구매분이 목록에 남은 채 registrable이 false로 나갈 수 있다. 어느 시점과도 맞지 않는 답이다.
    @Transactional(readOnly = true)
    fun execute(buyerId: AccountId, page: Int, size: Int): StoragePage {
        val query = pageValidator.validate(page, size)
        return storageReader.findPage(buyerId, query)
    }
}
