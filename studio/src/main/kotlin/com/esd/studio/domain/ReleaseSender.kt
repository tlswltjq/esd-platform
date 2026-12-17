package com.esd.studio.domain

import com.esd.studio.storage.CatalogCallFailedException
import com.esd.studio.storage.CatalogClient
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청을 catalog에 넘긴다.
@Component
class ReleaseSender(
    private val catalogClient: CatalogClient,
) {
    // catalog가 출시를 저장한 시각을 돌려준다. catalog가 받지 못하면 CatalogUnavailableException을 던진다.
    fun send(releaseRequestId: ReleaseRequestId, snapshotJson: String): Instant {
        try {
            // DB(timestamptz)는 마이크로초까지 담는다.
            return catalogClient.sendRelease(releaseRequestId.value, snapshotJson).truncatedTo(ChronoUnit.MICROS)
        } catch (e: CatalogCallFailedException) {
            throw CatalogUnavailableException(e)
        }
    }
}
