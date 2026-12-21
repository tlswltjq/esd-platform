package com.esd.e2e

import java.util.Base64

// 테스트가 쓰는 전체 환경. 처음 쓸 때 한 번 뜨고 테스트 JVM이 끝날 때 함께 내려간다.
//   PostgreSQL 하나(payment), MySQL 하나(order), Kafka broker 하나, 가짜 catalog,
//   order 한 프로세스, payment 두 프로세스(인스턴스가 여럿일 때의 동작을 본다), payment와 order 사이의 proxy.
object Platform {
    // 서비스 사이의 내부 토큰 키. 테스트 전용 값이다.
    private val GATEWAY_TO_PAYMENT_KEY = key("e2e-gateway-to-payment-key-32-bytes")
    private val GATEWAY_TO_ORDER_KEY = key("e2e-gateway-to-order-key-32-bytes!!")
    private val PAYMENT_TO_ORDER_KEY = key("e2e-payment-to-order-key-32-bytes!!")
    private val ORDER_TO_CATALOG_KEY = key("e2e-order-to-catalog-key-32-bytes!!")
    private const val KID = "e2e-key"
    private const val PAYMENT_KID = "e2e-payment-key"

    val paymentDb: Db
    val orderDb: Db
    val order: ServiceProcess
    val orderProxy: OrderProxy

    // payment의 두 인스턴스. 같은 DB와 같은 broker를 쓴다.
    val payments: List<ServiceProcess>

    val paymentTokens = Tokens(audience = "payment", kid = KID, key = GATEWAY_TO_PAYMENT_KEY)
    val orderTokens = Tokens(audience = "order", kid = KID, key = GATEWAY_TO_ORDER_KEY)

    init {
        val paymentDbUrl = Postgres.createDatabase("payment")
        // order는 MySQL, payment는 아직 PostgreSQL이다(#492). payment를 옮기면 PostgreSQL을 뺀다.
        val orderDbUrl = MySql.createDatabase("orders")
        paymentDb = Db(paymentDbUrl, Postgres.username, Postgres.password)
        orderDb = Db(orderDbUrl, MySql.username, MySql.password)

        order = ServiceProcess(
            name = "order",
            jar = System.getProperty("e2e.order.jar"),
            env = datasource(orderDbUrl, MySql.username, MySql.password) + mapOf(
                "KAFKA_BOOTSTRAP_SERVERS" to Kafka.bootstrapServers,
                "INTERNAL_TOKEN_KEYS" to "$KID:$GATEWAY_TO_ORDER_KEY,payment:$PAYMENT_KID:$PAYMENT_TO_ORDER_KEY",
                "CATALOG_URL" to FakeCatalog.url,
                "CATALOG_INTERNAL_TOKEN_KID" to KID,
                "CATALOG_INTERNAL_TOKEN_KEY" to ORDER_TO_CATALOG_KEY,
                // 만료 시각이 지난 PENDING 주문이 곧 EXPIRED가 되게 한다.
                "ORDER_EXPIRY_INTERVAL" to "500ms",
            ),
        )
        order.start()
        order.awaitUp()
        orderProxy = OrderProxy(order.url)

        payments = listOf("payment-1", "payment-2").map { name ->
            ServiceProcess(
                name = name,
                jar = System.getProperty("e2e.payment.jar"),
                env = datasource(paymentDbUrl, Postgres.username, Postgres.password) + mapOf(
                    "KAFKA_BOOTSTRAP_SERVERS" to Kafka.bootstrapServers,
                    "INTERNAL_TOKEN_KEYS" to "$KID:$GATEWAY_TO_PAYMENT_KEY",
                    // order를 직접 호출하지 않고 proxy를 거친다.
                    "ORDER_URL" to orderProxy.url,
                    "ORDER_INTERNAL_TOKEN_KID" to PAYMENT_KID,
                    "ORDER_INTERNAL_TOKEN_KEY" to PAYMENT_TO_ORDER_KEY,
                    // 끊긴 결제를 2초 뒤에 취소한다. 운영 기본값(5분)을 기다릴 수 없어 줄였다.
                    "PAYMENT_STALE_AFTER" to STALE_AFTER,
                    "PAYMENT_STALE_INTERVAL" to "300ms",
                    "PAYMENT_OUTBOX_INTERVAL" to "500ms",
                ),
            )
        }
        // 첫 인스턴스가 migration을 끝낸 뒤에 둘째를 띄운다.
        payments.forEach {
            it.start()
            it.awaitUp()
        }
    }

    const val STALE_AFTER = "2s"

    private fun datasource(url: String, username: String, password: String): Map<String, String> = mapOf(
        "SPRING_DATASOURCE_URL" to url,
        "SPRING_DATASOURCE_USERNAME" to username,
        "SPRING_DATASOURCE_PASSWORD" to password,
    )

    private fun key(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())
}
