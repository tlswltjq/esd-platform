package com.esd.auth.domain

import com.esd.auth.storage.AccountEntity
import com.esd.auth.storage.AccountRepository
import java.time.Instant
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component

// Implement 레이어. 계정 저장을 맡는다.
@Component
class AccountAppender(
    private val accountRepository: AccountRepository,
) {
    fun append(email: String, passwordHash: String): AccountId {
        val accountId = AccountId.generate()
        val entity = AccountEntity(
            accountId = accountId.value,
            email = email,
            passwordHash = passwordHash,
            createdAt = Instant.now(),
        )
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다.
            accountRepository.saveAndFlush(entity)
            return accountId
        } catch (e: DataIntegrityViolationException) {
            // 중복 확인을 동시에 통과한 요청은 여기서 걸린다. 같은 "이미 있는 이메일"로 바꾼다.
            if (isUniqueEmailViolation(e)) {
                throw DuplicateEmailException()
            }
            throw e
        }
    }

    private fun isUniqueEmailViolation(e: DataIntegrityViolationException): Boolean {
        val cause = e.cause as? ConstraintViolationException ?: return false
        return cause.constraintName?.contains(AccountEntity.UNIQUE_EMAIL_CONSTRAINT) == true
    }
}
