package com.esd.auth.storage

import com.esd.auth.MySqlTestConfiguration
import com.esd.auth.domain.AccountId
import com.esd.auth.domain.AccountType
import com.esd.auth.domain.NewAccount
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val accountRepository: AccountRepository,
    @param:Autowired private val accountJpaRepository: AccountJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    @Test
    @DisplayName("대소문자만 다른 문자열은 다른 값이다: 유일 제약에 걸리지 않고, 조회도 구분한다")
    fun stringsCompareByBytes() {
        accountRepository.append(AccountId.generate(), account("case_login", "case@example.com"), Instant.now())
        accountRepository.append(AccountId.generate(), account("CASE_LOGIN", "CASE@example.com"), Instant.now())

        assertEquals("case@example.com", accountJpaRepository.findByLoginId("case_login")!!.email)
        assertEquals("CASE@example.com", accountJpaRepository.findByLoginId("CASE_LOGIN")!!.email)
        assertNull(accountJpaRepository.findByLoginId("Case_Login"))
    }

    @Test
    @DisplayName("시각은 microsecond까지 UTC로 저장되고 같은 값으로 읽힌다")
    fun instantsAreStoredInUtc() {
        val createdAt = Instant.parse("2026-07-01T23:30:00.123456Z")
        val accountId = AccountId.generate()
        accountRepository.append(accountId, account("utc_login", "utc@example.com"), createdAt)

        val stored = jdbcClient.sql("select cast(created_at as char) from account where id = :id")
            .param("id", accountId.value).query(String::class.java).single()
        assertEquals("2026-07-01 23:30:00.123456", stored)
        assertEquals(createdAt, accountJpaRepository.findById(accountId.value).get().createdAt)
    }

    @Test
    @DisplayName("격리 수준은 REPEATABLE READ다")
    fun isolationIsRepeatableRead() {
        val isolation = jdbcClient.sql("select @@transaction_isolation").query(String::class.java).single()
        assertEquals("REPEATABLE-READ", isolation)
    }

    private fun account(loginId: String, email: String): NewAccount = NewAccount(loginId, AccountType.MEMBER, email, "hash")
}
