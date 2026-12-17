package com.esd.catalog.api

import com.esd.catalog.application.ReceiveRelease
import com.esd.catalog.domain.Release
import com.esd.catalog.domain.ReleaseSnapshot
import java.time.Instant
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 서비스 간 내부 API(/internal/)다. 게이트웨이는 이 경로를 라우팅하지 않는다.
// 호출 권한은 SecurityConfiguration에 경로별로 모여 있다.
@RestController
class InternalReleaseController(
    private val receiveRelease: ReceiveRelease,
) {
    // studio의 출시 요청을 받는다. 새로 저장하면 201, 이미 받은 요청이면 200이다. 둘 다 저장된 출시를 답한다.
    @PostMapping("/internal/releases")
    fun receive(@RequestBody request: ReceiveReleaseRequest): ResponseEntity<ReleaseResponse> {
        val received = receiveRelease.execute(request.releaseRequestId, request.snapshot)
        val status = if (received.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(ReleaseResponse.from(received.release))
    }
}

// 요청 본문. 빠진 필드가 있으면 컨트롤러에 닿기 전에 400이다.
class ReceiveReleaseRequest(
    // studio가 만든 출시 요청 id(rel_). catalog도 이 값을 출시의 id로 쓴다.
    val releaseRequestId: String,
    // 승인된 심사 요청의 스냅샷.
    val snapshot: ReleaseSnapshot,
)

class ReleaseResponse(
    val id: String,
    val projectId: String,
    val productCode: String,
    val contentVersion: Long,
    val releasedAt: Instant,
) {
    companion object {
        fun from(release: Release): ReleaseResponse = ReleaseResponse(
            id = release.id.value,
            projectId = release.projectId,
            productCode = release.productCode,
            contentVersion = release.contentVersion,
            releasedAt = release.releasedAt,
        )
    }
}
