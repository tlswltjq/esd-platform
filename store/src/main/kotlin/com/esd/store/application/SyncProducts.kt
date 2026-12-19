package com.esd.store.application

import com.esd.store.domain.CatalogScanner
import com.esd.store.domain.ProductRefresher
import com.esd.store.domain.SyncResult
import org.springframework.stereotype.Service

// Business 레이어. 동기화 한 회차다. catalog 목록을 첫 페이지부터 끝까지 읽어 사본을 정본에 맞춘다.
// 사본이 없거나 버전이 낮은 상품만 상세를 받아 반영한다.
@Service
class SyncProducts(
    private val catalogScanner: CatalogScanner,
    private val productRefresher: ProductRefresher,
) {
    // 트랜잭션을 열지 않는다. catalog HTTP 호출 동안 DB 연결을 쥐지 않으려는 것이다.
    // 상품 하나의 반영은 upsert 한 문장이라 그 자체로 원자적이다.
    // catalog 호출이 실패하면 CatalogUnavailableException으로 회차를 중단한다. 그때까지 반영한 사본은 남는다.
    // 회차 도중 catalog에 출시가 생기면 목록이 밀려 같은 상품을 두 번 읽을 수 있다. 버전 비교라 결과는 같다.
    fun execute(): SyncResult {
        var scanned = 0
        var applied = 0
        for (listed in catalogScanner.pages()) {
            scanned += listed.versions.size
            applied += productRefresher.refresh(listed.versions)
        }
        return SyncResult(scanned, applied)
    }
}
