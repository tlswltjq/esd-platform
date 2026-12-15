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
    fun append(account: NewAccount): AccountId {
        val accountId = AccountId.generate()
        val entity = AccountEntity(
            accountId = accountId.value,
            loginId = account.loginId,
            type = account.type.name,
            email = account.email,
            passwordHash = account.passwordHash,
            createdAt = Instant.now(),
        )
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다.
            accountRepository.saveAndFlush(entity)
            return accountId
        } catch (e: DataIntegrityViolationException) {
            // 중복 확인을 동시에 통과한 요청은 여기서 걸린다. 중복 확인이 던지는 것과 같은 예외로 바꾼다.
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            when {
                violated.contains(AccountEntity.UNIQUE_LOGIN_ID_CONSTRAINT) -> throw DuplicateLoginIdException()
                violated.contains(AccountEntity.UNIQUE_TYPE_EMAIL_CONSTRAINT) -> throw DuplicateEmailException()
                else -> throw e
            }
        }
    }
}
