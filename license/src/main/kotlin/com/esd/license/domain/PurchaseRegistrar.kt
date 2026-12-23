package com.esd.license.domain

import com.esd.license.storage.LicenseRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 보관함의 구매분을 등록해 보유권으로 만든다(registrar = 등록을 맡는 것).
// 호출하는 쪽의 트랜잭션 안에서 쓴다.
@Component
class PurchaseRegistrar(
    private val licenseRepository: LicenseRepository,
    private val clock: Clock,
) {
    // 그 구매자의 구매분을 REGISTERED로 바꿔 돌려준다. 이미 등록한 구매분이면 그대로 돌려준다.
    // 없는 구매분, 남의 구매분, id 형식 오류는 LicenseNotFoundException이고,
    // 같은 게임의 등록된 구매분이 이미 있으면 AlreadyOwnedException이다.
    // 행을 잠근 뒤에 상태를 본다. 같은 구매분의 요청이 겹쳐도 한 번만 바뀐다.
    // 가졌는지는 먼저 조회하지 않고 유일 제약에 맡긴다. 같은 게임의 구매분 둘을 동시에 등록해도 하나만 통과한다.
    fun register(buyerId: AccountId, rawLicenseId: String): License {
        val licenseId = LicenseId.parse(rawLicenseId) ?: throw LicenseNotFoundException()
        val license = licenseRepository.lock(licenseId)?.takeIf { it.buyerId == buyerId } ?: throw LicenseNotFoundException()
        if (license.status == LicenseStatus.REGISTERED) {
            return license
        }
        val registered = license.registered(Instant.now(clock))
        licenseRepository.update(registered)
        return registered
    }
}
