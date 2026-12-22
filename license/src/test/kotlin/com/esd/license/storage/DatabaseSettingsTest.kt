package com.esd.license.storage

import com.esd.license.MySqlTestConfiguration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다. license의 유일 제약도 여기서 본다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val licenseJpaRepository: LicenseJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    @Test
    @DisplayName("대소문자만 다른 상품 코드는 다른 상품이다")
    fun stringsCompareByBytes() {
        insert("lic_case_lower", "buyer_case", "game", "ord_case_lower", "REGISTERED")
        insert("lic_case_upper", "buyer_case", "GAME", "ord_case_upper", "REGISTERED")

        assertEquals(
            listOf("lic_case_lower"),
            jdbcClient.sql("select id from license where buyer_id = 'buyer_case' and product_code = 'game'").query(String::class.java).list(),
        )
    }

    @Test
    @DisplayName("시각은 microsecond까지 UTC로 저장되고 같은 값으로 읽힌다")
    fun instantsAreStoredInUtc() {
        val acquiredAt = Instant.parse("2026-07-01T23:30:00.123456Z")
        insert("lic_utc", "buyer_utc", "game", "ord_utc", "STORED", acquiredAt)

        val stored = jdbcClient.sql("select cast(acquired_at as char) from license where id = 'lic_utc'").query(String::class.java).single()
        assertEquals("2026-07-01 23:30:00.123456", stored)
        assertEquals(acquiredAt, licenseJpaRepository.findById("lic_utc").get().acquiredAt)
    }

    @Test
    @DisplayName("격리 수준은 REPEATABLE READ다")
    fun isolationIsRepeatableRead() {
        assertEquals("REPEATABLE-READ", jdbcClient.sql("select @@transaction_isolation").query(String::class.java).single())
    }

    @Test
    @DisplayName("주문 하나에 구매분은 하나다")
    fun oneLicensePerOrder() {
        insert("lic_order_1", "buyer_order", "game", "ord_same", "STORED")

        assertThrows(DuplicateKeyException::class.java) { insert("lic_order_2", "buyer_order", "game", "ord_same", "STORED") }
    }

    @Test
    @DisplayName("구매자는 상품 하나에 등록된 구매분을 하나만 가진다. 보관함의 구매분은 여럿일 수 있다")
    fun oneRegisteredLicensePerBuyerAndProduct() {
        insert("lic_reg_1", "buyer_reg", "game", "ord_reg_1", "REGISTERED")
        insert("lic_reg_2", "buyer_reg", "game", "ord_reg_2", "STORED")
        insert("lic_reg_3", "buyer_reg", "game", "ord_reg_3", "STORED")
        // 다른 구매자, 다른 상품은 따로다.
        insert("lic_reg_4", "buyer_reg_other", "game", "ord_reg_4", "REGISTERED")
        insert("lic_reg_5", "buyer_reg", "game-2", "ord_reg_5", "REGISTERED")

        assertThrows(DuplicateKeyException::class.java) { insert("lic_reg_6", "buyer_reg", "game", "ord_reg_6", "REGISTERED") }
        // 보관함의 구매분을 등록으로 바꾸는 것도 막힌다.
        assertThrows(DuplicateKeyException::class.java) {
            jdbcClient.sql("update license set status = 'REGISTERED', registered_at = acquired_at where id = 'lic_reg_2'").update()
        }
    }

    private fun insert(id: String, buyerId: String, productCode: String, orderId: String, status: String, acquiredAt: Instant = Instant.parse("2026-12-01T00:00:00Z")) {
        jdbcClient.sql(
            """
            insert into license (id, buyer_id, product_code, title, content_version, order_id, status, acquired_at, registered_at)
            values (:id, :buyerId, :productCode, 'title', 1, :orderId, :status, :acquiredAt, :registeredAt)
            """,
        )
            .param("id", id).param("buyerId", buyerId).param("productCode", productCode).param("orderId", orderId).param("status", status)
            .param("acquiredAt", java.sql.Timestamp.from(acquiredAt))
            .param("registeredAt", if (status == "REGISTERED") java.sql.Timestamp.from(acquiredAt) else null)
            .update()
    }
}
