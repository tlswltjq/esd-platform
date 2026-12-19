package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import org.springframework.stereotype.Component

// Implement 레이어. 새 계정이 기존 계정과 겹치는지(duplicate) 확인한다.
// 확인을 동시에 통과한 요청은 저장할 때 유일 제약에 걸린다(AccountAppender).
@Component
class DuplicateAccountChecker(
    private val accountRepository: AccountRepository,
) {
    // 로그인 아이디는 타입과 상관없이 하나다. 이미 있으면 DuplicateLoginIdException이다.
    fun checkLoginId(loginId: String) {
        if (accountRepository.existsByLoginId(loginId)) {
            throw DuplicateLoginIdException()
        }
    }

    // 이메일은 타입마다 하나다. 이미 있으면 DuplicateEmailException이다.
    fun checkEmail(type: AccountType, email: String) {
        if (accountRepository.existsByTypeAndEmail(type, email)) {
            throw DuplicateEmailException()
        }
    }

    // 그 아이디의 심사자 계정이 이미 있는가.
    // 같은 아이디를 다른 타입의 계정이 쓰고 있으면 LoginIdTakenByOtherTypeException이다.
    // 누가 같은 아이디로 먼저 가입해 두었다면 그 계정을 심사자로 여기면 안 된다.
    fun reviewerExists(loginId: String): Boolean {
        val existingType = accountRepository.findTypeByLoginId(loginId) ?: return false
        if (existingType != AccountType.REVIEWER) {
            throw LoginIdTakenByOtherTypeException()
        }
        return true
    }
}
