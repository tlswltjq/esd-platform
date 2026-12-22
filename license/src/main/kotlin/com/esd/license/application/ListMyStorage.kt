package com.esd.license.application

import com.esd.license.domain.AccountId
import com.esd.license.domain.PageValidator
import com.esd.license.domain.StoragePage
import com.esd.license.domain.StorageReader
import org.springframework.stereotype.Service

// Business 레이어. 구매자의 보관함을 최근 순으로 한 페이지 읽는다.
// 조회만 하므로 트랜잭션을 열지 않는다.
@Service
class ListMyStorage(
    private val pageValidator: PageValidator,
    private val storageReader: StorageReader,
) {
    fun execute(buyerId: AccountId, page: Int, size: Int): StoragePage {
        val query = pageValidator.validate(page, size)
        return storageReader.findPage(buyerId, query)
    }
}
