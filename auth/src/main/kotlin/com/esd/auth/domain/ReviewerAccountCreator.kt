package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import org.springframework.stereotype.Component

// Implement 레이어. 심사자 계정을 만든다(create = 만들다). 이미 있으면 그대로 둔다.
// 심사자는 가입으로 만들 수 없어서 기동할 때 이것으로만 생긴다(EnsureReviewerAccount).
@Component
class ReviewerAccountCreator(
    private val passwordHasher: PasswordHasher,
    private val accountAppender: AccountAppender,
    private val accountRepository: AccountRepository,
) {
    // 새로 만들었으면 true, 그 아이디의 심사자 계정이 이미 있어 그대로 두었으면 false다.
    // 이미 있으면 비밀번호와 이메일을 덮어쓰지 않는다. 기동할 때마다 결과가 같다.
    // 인스턴스 둘이 동시에 처음 기동해도 하나가 만들고 다른 하나는 false를 받는다(#465).
    // 늦은 쪽의 저장은 앞의 것이 커밋될 때까지 기다렸다가 유일 제약 위반을 받는다.
    // 트랜잭션 밖에서 부른다. 저장은 그것 하나로 커밋되고, 겹쳐서 실패한 뒤의 조회는 그 뒤에 한다.
    // 트랜잭션 안에서 부르면 유일 제약 위반이 그 트랜잭션을 rollback으로 표시해 조회를 이어 갈 수 없다.
    // 저장하지 못했으면 무엇과 겹쳤는지 읽어서 가른다. 유일 제약이 둘이라 예외의 종류만으로는 가를 수 없다.
    //   그 아이디의 심사자 계정이 있다               -> false.
    //   그 아이디를 다른 타입의 계정이 쓰고 있다     -> LoginIdTakenByOtherTypeException.
    //     누가 같은 아이디로 먼저 가입해 두었다면 그 계정을 심사자로 여기면 안 된다.
    //   그 아이디의 계정이 없다                      -> DuplicateEmailException. 다른 심사자가 그 이메일을 쓰고 있다.
    fun createIfAbsent(loginId: String, email: String, rawPassword: String): Boolean {
        val account = NewAccount(loginId, AccountType.REVIEWER, email, passwordHasher.hash(rawPassword))
        if (append(account)) {
            return true
        }
        return when (accountRepository.findTypeByLoginId(loginId)) {
            AccountType.REVIEWER -> false
            null -> throw DuplicateEmailException()
            else -> throw LoginIdTakenByOtherTypeException()
        }
    }

    // 저장했으면 true, 기존 계정과 겹쳐 저장하지 못했으면 false다.
    private fun append(account: NewAccount): Boolean =
        try {
            accountAppender.append(account)
            true
        } catch (e: DuplicateLoginIdException) {
            false
        } catch (e: DuplicateEmailException) {
            false
        }
}
