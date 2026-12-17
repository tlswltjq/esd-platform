package com.esd.studio.domain

import com.esd.studio.storage.CatalogCallFailedException
import com.esd.studio.storage.CatalogClient
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 출시를 catalog 서비스에 요청한다.
@Component
class ReleaseSender(
    private val catalogClient: CatalogClient,
) {
    // catalog가 저장한 출시 시각을 돌려준다. 호출에 실패하면 CatalogUnavailableException을 던진다.
    fun send(id: ReleaseRequestId, snapshotJson: String): Instant {
        try {
            return catalogClient.sendRelease(id.value, snapshotJson)
        } catch (e: CatalogCallFailedException) {
            throw CatalogUnavailableException(e)
        }
    }
}
