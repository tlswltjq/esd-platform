package com.esd.license.domain

import com.esd.license.storage.LicenseRepository
import org.springframework.stereotype.Component

// Implement 레이어. 보관함 조회를 맡는다.
@Component
class StorageReader(
    private val licenseRepository: LicenseRepository,
) {
    // 그 구매자의 보관함(STORED)을 최근 순으로 한 페이지 읽는다. 저장한 시각이 같으면 id 역순이다.
    // 구매분마다 지금 등록할 수 있는지를 붙인다. 그 페이지에 나온 게임 가운데 이미 등록한 것을 한 번에 찾아서 본다.
    fun findPage(buyerId: AccountId, query: PageQuery): StoragePage {
        val stored = licenseRepository.findStoredPage(buyerId, query)
        val owned = licenseRepository.findRegisteredProductCodes(buyerId, stored.items.map { it.productCode }.toSet())
        return StoragePage(
            items = stored.items.map { StoredPurchase(it, registrable = it.productCode !in owned) },
            page = query.page,
            size = query.size,
            total = stored.total,
        )
    }
}
