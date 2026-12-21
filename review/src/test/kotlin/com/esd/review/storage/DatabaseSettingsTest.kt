package com.esd.review.storage

import com.esd.review.MySqlTestConfiguration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다. "없으면 넣기"는 넣었으면 1, 이미 있으면 0이다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val reviewReceiptJpaRepository: ReviewReceiptJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
    @param:Autowired private val transactionTemplate: TransactionTemplate,
) {
    @Test
    @DisplayName("없으면 넣기는 넣었으면 1, 이미 있으면 0을 돌려주고 처음 값을 그대로 둔다")
    fun insertIfAbsentReturnsWhatHappened() {
        val decidedAt = Instant.parse("2026-12-01T00:00:00Z")

        assertEquals(1, insert("rvw_settings_once", "ACCEPTED", decidedAt))
        assertEquals(0, insert("rvw_settings_once", "REJECTED", decidedAt.plusSeconds(1)))
        assertEquals("ACCEPTED", reviewReceiptJpaRepository.findById("rvw_settings_once").get().outcome)
    }

    @Test
    @DisplayName("대소문자만 다른 id는 다른 값이다")
    fun stringsCompareByBytes() {
        val decidedAt = Instant.parse("2026-12-01T00:00:00Z")

        assertEquals(1, insert("rvw_settings_case", "ACCEPTED", decidedAt))
        assertEquals(1, insert("RVW_SETTINGS_CASE", "REJECTED", decidedAt))
        assertEquals("ACCEPTED", reviewReceiptJpaRepository.findById("rvw_settings_case").get().outcome)
        assertFalse(reviewReceiptJpaRepository.findById("Rvw_Settings_Case").isPresent)
    }

    @Test
    @DisplayName("시각은 microsecond까지 UTC로 저장되고 같은 값으로 읽힌다")
    fun instantsAreStoredInUtc() {
        val decidedAt = Instant.parse("2026-07-01T23:30:00.123456Z")
        insert("rvw_settings_utc", "ACCEPTED", decidedAt)

        val stored = jdbcClient.sql("select cast(decided_at as char) from review_receipt where review_request_id = 'rvw_settings_utc'")
            .query(String::class.java).single()
        assertEquals("2026-07-01 23:30:00.123456", stored)
        assertEquals(decidedAt, reviewReceiptJpaRepository.findById("rvw_settings_utc").get().decidedAt)
    }

    @Test
    @DisplayName("격리 수준은 REPEATABLE READ다")
    fun isolationIsRepeatableRead() {
        assertEquals("REPEATABLE-READ", jdbcClient.sql("select @@transaction_isolation").query(String::class.java).single())
    }

    private fun insert(id: String, outcome: String, decidedAt: Instant): Int =
        transactionTemplate.execute { reviewReceiptJpaRepository.insertIfAbsent(id, outcome, decidedAt) }!!
}
