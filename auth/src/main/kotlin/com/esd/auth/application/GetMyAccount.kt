package com.esd.auth.application

import com.esd.auth.domain.AccountId
import com.esd.auth.domain.AccountNotFoundException
import com.esd.auth.domain.AccountProfile
import com.esd.auth.domain.AccountReader
import org.springframework.stereotype.Service

// Business 레이어. 로그인한 계정 자신의 정보를 읽는다.
// 읽기 한 번이라 트랜잭션을 열지 않는다.
@Service
class GetMyAccount(
    private val accountReader: AccountReader,
) {
    fun execute(accountId: AccountId): AccountProfile =
        accountReader.findProfile(accountId) ?: throw AccountNotFoundException()
}
