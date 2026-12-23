package com.esd.license.api

import com.esd.license.application.ListMyStorage
import com.esd.license.application.RegisterPurchase
import com.esd.license.domain.License
import com.esd.license.domain.StoragePage
import com.esd.license.domain.StoredPurchase
import java.time.Instant
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 요청을 받아 Business에 넘기고 응답을 만든다. 기능 하나에 Business 클래스 하나가 대응한다.
// 누가 호출할 수 있는지는 여기에 적지 않는다. SecurityConfiguration에 경로별로 모여 있다(구매자만).
// @AuthenticationPrincipal은 Security가 내부 토큰에서 확인해 둔 "요청한 계정"을 받는다.
@RestController
class StorageController(
    private val listMyStorage: ListMyStorage,
    private val registerPurchase: RegisterPurchase,
) {
    // 내 보관함. 아직 등록하지 않은 구매분의 목록이고 최근 순이다.
    @GetMapping("/storage")
    fun list(
        @AuthenticationPrincipal buyer: AccountCaller,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): StorageListResponse = StorageListResponse.from(listMyStorage.execute(buyer.accountId, page, size))

    // 구매분을 등록한다. 본문은 없다. 이미 등록한 구매분이면 그대로 답한다(200).
    // 없는 구매분, 남의 구매분, id 형식 오류는 모두 404다. 같은 게임을 이미 가졌으면 409다.
    @PostMapping("/storage/{licenseId}/registration")
    fun register(@AuthenticationPrincipal buyer: AccountCaller, @PathVariable licenseId: String): LicenseResponse =
        LicenseResponse.from(registerPurchase.execute(buyer.accountId, licenseId))
}

data class StoredPurchaseResponse(
    val id: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
    val orderId: String,
    val acquiredAt: Instant,
    // 지금 등록할 수 있는가. 같은 게임을 이미 가졌으면 false다.
    val registrable: Boolean,
) {
    companion object {
        fun from(stored: StoredPurchase): StoredPurchaseResponse = StoredPurchaseResponse(
            id = stored.license.id.value,
            productCode = stored.license.productCode,
            title = stored.license.title,
            contentVersion = stored.license.contentVersion,
            orderId = stored.license.orderId.value,
            acquiredAt = stored.license.acquiredAt,
            registrable = stored.registrable,
        )
    }
}

data class StorageListResponse(
    val items: List<StoredPurchaseResponse>,
    val page: Int,
    val size: Int,
    val total: Long,
) {
    companion object {
        fun from(page: StoragePage): StorageListResponse =
            StorageListResponse(page.items.map { StoredPurchaseResponse.from(it) }, page.page, page.size, page.total)
    }
}

data class LicenseResponse(
    val id: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
    val orderId: String,
    val status: String,
    val acquiredAt: Instant,
    val registeredAt: Instant?,
) {
    companion object {
        fun from(license: License): LicenseResponse = LicenseResponse(
            id = license.id.value,
            productCode = license.productCode,
            title = license.title,
            contentVersion = license.contentVersion,
            orderId = license.orderId.value,
            status = license.status.name,
            acquiredAt = license.acquiredAt,
            registeredAt = license.registeredAt,
        )
    }
}
