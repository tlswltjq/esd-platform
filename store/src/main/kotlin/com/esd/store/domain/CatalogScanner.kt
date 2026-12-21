package com.esd.store.domain

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component

// Implement 레이어. catalog 목록을 첫 페이지부터 끝까지 훑는다(scan).
@Component
@EnableConfigurationProperties(SyncProperties::class)
class CatalogScanner(
    private val catalogProductReader: CatalogProductReader,
    private val syncProperties: SyncProperties,
) {
    // 페이지를 하나씩 읽어 넘긴다. 다음 페이지는 앞 페이지를 다 쓴 뒤에 읽는다.
    // catalog가 다음 페이지가 없다고 답할 때까지(next가 null) 읽는다. 페이지 수의 상한은 없다.
    // 상품 코드 순으로 앞 페이지의 마지막 코드 뒤를 읽으므로(keyset), 훑는 도중 출시가 생겨도 이미 읽은 자리가 밀리지 않는다.
    // catalog 호출이 실패하면 CatalogUnavailableException이다. 그래서 끝까지 읽지 못한 회차는 정상으로 끝나지 않는다.
    fun pages(): Sequence<CatalogProductPage> = sequence {
        var after: String? = null
        do {
            val listed = catalogProductReader.readPage(after, syncProperties.pageSize)
            yield(listed)
            after = listed.next
        } while (after != null)
    }
}
