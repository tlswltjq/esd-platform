package com.esd.order.api

import com.esd.order.MySqlTestConfiguration
import com.esd.order.api.OrderClient.Companion.field
import com.esd.order.api.OrderClient.Companion.memberToken
import java.util.UUID
import javax.sql.DataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.annotation.DirtiesContext

// 주기 실행을 켠 서버를 띄운다. 다른 테스트의 주문을 바꾸지 않게 이 클래스가 끝나면 컨텍스트를 닫는다.
@Tag("db")
@DirtiesContext
@Import(MySqlTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["order.expiry.enabled=true", "order.expiry.interval=200ms"],
)
class OrderExpirySchedulerTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val dataSource: DataSource,
) {
    private val order = OrderClient(port)

    @Test
    @DisplayName("scheduler가 만료 시각이 지난 PENDING 주문을 EXPIRED로 바꾼다")
    fun expiresOnSchedule() {
        val buyer = memberToken("usr_" + UUID.randomUUID().toString().replace("-", ""))
        FakeCatalog.reset()
        FakeCatalog.put(FakeCatalog.Product("expire-scheduled-1"))
        val id = field(order.createOrder("expire-scheduled-1", token = buyer), "id")
        dataSource.connection.use { connection ->
            connection.prepareStatement("update orders set expires_at = utc_timestamp(6) - interval 1 second where id = ?").use { statement ->
                statement.setString(1, id)
                statement.executeUpdate()
            }
        }

        var status = ""
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            status = field(order.get("/orders/$id", buyer), "status")
            if (status == "EXPIRED") break
            Thread.sleep(100)
        }

        assertEquals("EXPIRED", status)
    }
}
