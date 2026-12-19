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
    // 빈 페이지가 오거나 전체 수만큼 읽으면 끝낸다. catalog가 받는 page의 상한을 넘지 않는다.
    // catalog 호출이 실패하면 CatalogUnavailableException이다.
    fun pages(): Sequence<CatalogProductPage> = sequence {
        val size = syncProperties.pageSize
        var page = 0
        while (page <= SyncProperties.MAX_PAGE) {
            val listed = catalogProductReader.readPage(page, size)
            yield(listed)
            page++
            if (listed.versions.isEmpty() || page.toLong() * size >= listed.total) {
                break
            }
        }
    }
}
