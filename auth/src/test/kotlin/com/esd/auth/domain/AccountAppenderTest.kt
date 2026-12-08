package com.esd.auth.domain

import com.esd.auth.PostgresTestConfiguration
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest
class AccountAppenderTest(
    @param:Autowired private val accountAppender: AccountAppender,
) {
    // 중복 확인(AccountReader)을 거치지 않고 바로 저장한다. 동시에 들어온 두 요청 중 늦은 쪽이 겪는 상황이다.
    @Test
    @DisplayName("DB 유일 제약에 걸린 저장은 DuplicateEmailException으로 바뀐다")
    fun translatesUniqueViolation() {
        accountAppender.append("appender-dup@example.com", "hash-1")

        assertThrows(DuplicateEmailException::class.java) {
            accountAppender.append("appender-dup@example.com", "hash-2")
        }
    }
}
