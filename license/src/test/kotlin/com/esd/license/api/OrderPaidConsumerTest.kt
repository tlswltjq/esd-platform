package com.esd.license.api

import com.esd.license.MySqlTestConfiguration
import com.esd.license.TestKafka
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient

// order가 발행하는 결제 완료(order.order-paid)를 받아 구매분을 보관함에 넣는다.
// order 대신 테스트가 embedded broker에 발행한다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest
class OrderPaidConsumerTest(
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    private companion object {
        const val TOPIC = OrderPaidConsumer.TOPIC
    }

    @Test
    @DisplayName("결제 완료를 받으면 구매분을 STORED로 저장한다. 등록 시각은 없다")
    fun storesPurchase() {
        val orderId = newOrderId()
        val buyerId = newBuyerId()
        val before = Instant.now().minusSeconds(1)

        publish(orderId, buyerId, "space-run", title = """우주 \"달리기\" \\ 1""", contentVersion = 3)
        awaitConsumed()

        val row = rows(orderId).single()
        assertTrue(Regex("^lic_[0-9a-f]{32}$").matches(row["id"] as String), row.toString())
        assertEquals(buyerId, row["buyer_id"])
        assertEquals("space-run", row["product_code"])
        assertEquals("""우주 "달리기" \ 1""", row["title"])
        assertEquals(3L, row["content_version"])
        assertEquals("STORED", row["status"])
        assertNull(row["registered_at"])
        val acquiredAt = (row["acquired_at"] as java.time.LocalDateTime).toInstant(java.time.ZoneOffset.UTC)
        assertTrue(!acquiredAt.isBefore(before) && !acquiredAt.isAfter(Instant.now().plusSeconds(1)), "acquiredAt=$acquiredAt")
    }

    @Test
    @DisplayName("같은 주문의 결제 완료를 다시 받아도 구매분은 하나다. 처음 저장한 값이 남는다")
    fun storesOncePerOrder() {
        val orderId = newOrderId()
        val buyerId = newBuyerId()

        publish(orderId, buyerId, "once-game", title = "처음 제목")
        publish(orderId, buyerId, "once-game", title = "처음 제목")
        // 같은 주문 id에 다른 내용이 와도 덮어쓰지 않는다.
        publish(orderId, buyerId, "once-game", title = "다른 제목")
        awaitConsumed()

        val row = rows(orderId).single()
        assertEquals("처음 제목", row["title"])
        assertTrue(deadLetters(orderId).isEmpty())
    }

    @Test
    @DisplayName("같은 구매자가 같은 게임을 다시 사면 구매분이 하나 더 보관함에 들어간다")
    fun storesRepurchase() {
        val buyerId = newBuyerId()
        val first = newOrderId()
        val second = newOrderId()

        publish(first, buyerId, "again-game")
        publish(second, buyerId, "again-game")
        awaitConsumed()

        val stored = jdbcClient.sql("select order_id, status from license where buyer_id = :buyerId and product_code = 'again-game'")
            .param("buyerId", buyerId).query().listOfRows()
        assertEquals(setOf(first, second), stored.map { it["order_id"] }.toSet())
        assertEquals(listOf("STORED", "STORED"), stored.map { it["status"] })
    }

    @Test
    @DisplayName("받을 수 없는 결제 완료는 저장하지 않고 order.order-paid.dlt에 보관한 뒤 넘긴다. 뒤의 메시지는 처리한다")
    fun skipsUnacceptableMessages() {
        val buyerId = newBuyerId()
        val badBuyer = newOrderId()
        val badCode = newOrderId()
        val blankTitle = newOrderId()
        val longTitle = newOrderId()
        val zeroVersion = newOrderId()
        val missingField = newOrderId()
        val wrongType = newOrderId()
        val numberCode = newOrderId()
        val stringVersion = newOrderId()
        val floatVersion = newOrderId()
        val numberTitle = newOrderId()
        val notJson = newOrderId()
        val next = newOrderId()

        publish("not-an-id", buyerId, "bad-game")
        publish(badBuyer, "someone", "bad-game")
        publish(badCode, buyerId, "bad game!")
        publish(blankTitle, buyerId, "bad-game", title = " ")
        publish(longTitle, buyerId, "bad-game", title = "가".repeat(201))
        publish(zeroVersion, buyerId, "bad-game", contentVersion = 0)
        TestKafka.publish(TOPIC, missingField, """{"orderId":"$missingField","buyerId":"$buyerId","productCode":"bad-game","contentVersion":1}""")
        TestKafka.publish(TOPIC, wrongType, """{"orderId":"$wrongType","buyerId":"$buyerId","productCode":"bad-game","title":"t","contentVersion":"abc"}""")
        // JSON의 type이 다르면 값이 그럴듯해도 받지 않는다. 123을 "123"으로, "3"을 3으로 바꿔 받지 않는다.
        TestKafka.publish(TOPIC, numberCode, """{"orderId":"$numberCode","buyerId":"$buyerId","productCode":123,"title":"t","contentVersion":1}""")
        TestKafka.publish(TOPIC, stringVersion, """{"orderId":"$stringVersion","buyerId":"$buyerId","productCode":"bad-game","title":"t","contentVersion":"3"}""")
        TestKafka.publish(TOPIC, floatVersion, """{"orderId":"$floatVersion","buyerId":"$buyerId","productCode":"bad-game","title":"t","contentVersion":3.7}""")
        TestKafka.publish(TOPIC, numberTitle, """{"orderId":"$numberTitle","buyerId":"$buyerId","productCode":"bad-game","title":7,"contentVersion":1}""")
        TestKafka.publish(TOPIC, notJson, "not json")
        publish(next, buyerId, "good-game")
        awaitConsumed()

        val skipped = listOf(badBuyer, badCode, blankTitle, longTitle, zeroVersion, missingField, wrongType,
            numberCode, stringVersion, floatVersion, numberTitle, notJson)
        skipped.forEach { assertTrue(rows(it).isEmpty(), it) }
        skipped.forEach { assertEquals(1, deadLetters(it).size, it) }
        assertEquals(1, deadLetters("not-an-id").size)
        assertEquals(0, count("select count(*) from license where product_code in ('bad-game', 'bad game!', '123')"))
        assertEquals("STORED", rows(next).single()["status"])
        // 보관한 메시지는 본문 그대로다. 원래 위치와 예외 이름이 header에 있고 stack trace는 없다.
        val dead = deadLetters(notJson).single()
        assertEquals("not json", dead.value())
        assertEquals(TOPIC, String(dead.headers().lastHeader("kafka_dlt-original-topic").value()))
        assertNotNull(dead.headers().lastHeader("kafka_dlt-exception-fqcn"))
        assertNull(dead.headers().lastHeader("kafka_dlt-exception-stacktrace"))
    }

    private fun newOrderId(): String = "ord_" + UUID.randomUUID().toString().replace("-", "")

    private fun newBuyerId(): String = "usr_" + UUID.randomUUID().toString().replace("-", "")

    // order 대신 결제 완료를 발행한다. key는 주문 id다. title은 JSON으로 적은 글자를 준다.
    private fun publish(orderId: String, buyerId: String, productCode: String, title: String = "$productCode 제목", contentVersion: Long = 1) =
        TestKafka.publish(
            TOPIC,
            orderId,
            """{"orderId":"$orderId","buyerId":"$buyerId","productCode":"$productCode","title":"$title",""" +
                """"contentVersion":$contentVersion,"paidAt":"2026-12-22T10:00:03.123456Z"}""",
        )

    private fun awaitConsumed() = assertTrue(TestKafka.awaitConsumed(TOPIC), "license가 topic을 끝까지 읽지 못했다")

    private fun rows(orderId: String): List<Map<String, Any?>> =
        jdbcClient.sql("select * from license where order_id = :orderId").param("orderId", orderId).query().listOfRows()

    private fun count(sql: String): Int = jdbcClient.sql(sql).query(Int::class.java).single()

    private fun deadLetters(key: String) = TestKafka.read("$TOPIC.dlt").filter { it.key() == key }
}
