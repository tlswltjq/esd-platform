package com.esd.payment.domain

import java.util.UUID
import org.springframework.stereotype.Component

// Implement 레이어. 충전 요청의 입력을 본다. DB를 쓰지 않는다.
@Component
class ChargeRequestValidator {
    fun validate(requestId: String?, amount: Long?): ChargeRequest {
        if (requestId == null || amount == null || amount !in MIN_AMOUNT..MAX_AMOUNT) {
            throw InvalidChargeRequestException()
        }
        // UUID는 소문자로 맞춰 저장한다. 대소문자만 다른 값은 같은 키다.
        val normalized = requestId.lowercase()
        if (!UUID_PATTERN.matches(normalized) || runCatching { UUID.fromString(normalized) }.isFailure) {
            throw InvalidChargeRequestException()
        }
        return ChargeRequest(normalized, amount)
    }

    companion object {
        // 한 번에 충전할 수 있는 금액.
        const val MIN_AMOUNT = 1_000L
        const val MAX_AMOUNT = 1_000_000L

        private val UUID_PATTERN = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    }
}
