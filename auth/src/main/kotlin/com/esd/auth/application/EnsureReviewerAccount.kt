package com.esd.auth.application

import com.esd.auth.domain.ReviewerAccountCreator
import com.esd.auth.domain.SignupInputValidator
import org.springframework.stereotype.Service

// Business 레이어. 심사자 계정이 있게 한다. 없으면 만들고, 있으면 그대로 둔다.
// 심사자는 가입으로 만들 수 없어서, 기동할 때 이 흐름으로만 생긴다.
@Service
class EnsureReviewerAccount(
    private val signupInputValidator: SignupInputValidator,
    private val reviewerAccountCreator: ReviewerAccountCreator,
) {
    // 새로 만들었으면 true, 이미 있어서 그대로 두었으면 false를 돌려준다.
    // 값의 규칙은 가입과 같다. 타입만 가입에서 고를 수 없는 REVIEWER로 정해져 있다.
    // @Transactional을 붙이지 않는다. 저장이 겹쳐 실패한 뒤에 조회를 이어 가야 하기 때문이다(ReviewerAccountCreator). DB 쓰기는 계정 저장 하나다.
    fun execute(rawLoginId: String, rawEmail: String, rawPassword: String): Boolean {
        val loginId = signupInputValidator.normalizeLoginId(rawLoginId)
        val email = signupInputValidator.normalizeEmail(rawEmail)
        signupInputValidator.validatePassword(rawPassword)

        return reviewerAccountCreator.createIfAbsent(loginId, email, rawPassword)
    }
}
