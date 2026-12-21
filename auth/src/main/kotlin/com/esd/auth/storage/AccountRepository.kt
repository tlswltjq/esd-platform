package com.esd.auth.storage

import com.esd.auth.domain.AccountCredential
import com.esd.auth.domain.AccountId
import com.esd.auth.domain.AccountProfile
import com.esd.auth.domain.AccountType
import com.esd.auth.domain.DuplicateEmailException
import com.esd.auth.domain.DuplicateLoginIdException
import com.esd.auth.domain.NewAccount
import java.time.Instant
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Repository

// Data Access 레이어. 계정의 저장소다(store = 저장소). table account를 읽고 쓴다.
// domain 값을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class AccountRepository(
    private val accountJpaRepository: AccountJpaRepository,
) {
    // 새 계정을 저장한다. 로그인 아이디가 겹치면 DuplicateLoginIdException, 타입과 이메일이 겹치면 DuplicateEmailException이다.
    fun append(accountId: AccountId, account: NewAccount, createdAt: Instant) {
        val entity = AccountEntity(
            accountId = accountId.value,
            loginId = account.loginId,
            type = account.type.name,
            email = account.email,
            passwordHash = account.passwordHash,
            createdAt = createdAt,
        )
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다.
            accountJpaRepository.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            // 중복 확인을 동시에 통과한 요청은 여기서 걸린다. 중복 확인이 던지는 것과 같은 예외로 바꾼다.
            throw translate(e)
        }
    }

    // 그 로그인 아이디의 계정이 없으면 저장하고 true를 돌려준다. 있으면 아무것도 하지 않고 false다(#465).
    // 같은 아이디의 저장이 동시에 와도 하나만 true를 받는다. 타입과 이메일이 겹치면 DuplicateEmailException이다.
    fun appendIfLoginIdAbsent(accountId: AccountId, account: NewAccount, createdAt: Instant): Boolean =
        try {
            accountJpaRepository.insertIfLoginIdAbsent(
                accountId.value, account.loginId, account.type.name, account.email, account.passwordHash, createdAt,
            ) == 1
        } catch (e: DataIntegrityViolationException) {
            throw translate(e)
        }

    // 유일 제약 위반을 어느 중복인지에 따라 domain 예외로 바꾼다. 다른 위반이면 그대로 돌려준다.
    private fun translate(e: DataIntegrityViolationException): RuntimeException {
        val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
        return when {
            violated.contains(AccountEntity.UNIQUE_LOGIN_ID_CONSTRAINT) -> DuplicateLoginIdException()
            violated.contains(AccountEntity.UNIQUE_TYPE_EMAIL_CONSTRAINT) -> DuplicateEmailException()
            else -> e
        }
    }

    fun existsByLoginId(loginId: String): Boolean = accountJpaRepository.existsByLoginId(loginId)

    fun existsByTypeAndEmail(type: AccountType, email: String): Boolean = accountJpaRepository.existsByTypeAndEmail(type.name, email)

    // 로그인에 필요한 값만 꺼낸다. 없는 아이디면 null이다.
    fun findCredentialByLoginId(loginId: String): AccountCredential? = accountJpaRepository.findByLoginId(loginId)?.let {
        AccountCredential(accountId = AccountId(it.accountId), passwordHash = it.passwordHash)
    }

    // 없는 아이디면 null이다.
    fun findTypeByLoginId(loginId: String): AccountType? = accountJpaRepository.findByLoginId(loginId)?.let { AccountType.valueOf(it.type) }

    // 없는 id면 null이다.
    fun findProfile(accountId: AccountId): AccountProfile? = accountJpaRepository.findById(accountId.value).orElse(null)?.let {
        AccountProfile(accountId = accountId, loginId = it.loginId, type = AccountType.valueOf(it.type), email = it.email)
    }

    // 없는 id면 null이다.
    fun findType(accountId: AccountId): AccountType? =
        accountJpaRepository.findById(accountId.value).orElse(null)?.let { AccountType.valueOf(it.type) }
}
