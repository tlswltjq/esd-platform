package com.esd.catalog.api

import com.esd.catalog.TestKafka
import java.util.UUID

// studio 대신 출시 요청을 topic studio.release-requested에 발행한다. 테스트들이 함께 쓴다.
object Releases {
    const val TOPIC = "studio.release-requested"

    // 발행하고 catalog가 읽을 때까지 기다린다. 넘긴 메시지도 읽은 것으로 센다. key는 실제 studio처럼 프로젝트 id를 쓰지 않아도 된다.
    fun publish(body: String, key: String? = null) {
        TestKafka.publish(TOPIC, key, body)
        check(TestKafka.awaitConsumed(TOPIC)) { "catalog가 출시 요청을 읽지 않았다" }
    }

    fun newId(prefix: String): String = prefix + "_" + UUID.randomUUID().toString().replace("-", "")

    // 테스트끼리 상품이 겹치지 않게 매번 새 상품 코드를 쓴다.
    fun newCode(): String = "game." + UUID.randomUUID().toString().take(8)

    // studio가 발행하는 본문과 같은 모양.
    fun body(
        releaseRequestId: String,
        productCode: String = newCode(),
        projectId: String = newId("prj"),
        ownerId: String = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        contentVersion: Long = 3,
        title: String = "게임 제목",
    ): String = """
        {
          "releaseRequestId": "$releaseRequestId",
          "snapshot": {
            "projectId": "$projectId",
            "productCode": "$productCode",
            "ownerId": "$ownerId",
            "contentVersion": $contentVersion,
            "title": "$title",
            "shortDescription": "짧은 소개",
            "thumbnailUrl": "https://example.com/thumb.png",
            "videoUrl": null,
            "content": "본문",
            "price": 12000,
            "currency": "KRW",
            "genres": ["ACTION", "PUZZLE"],
            "buildId": "${newId("bld")}",
            "buildVersion": "1.0.0",
            "buildFileName": "game.zip",
            "buildFileSize": 1024,
            "buildChecksum": "${"a".repeat(64)}"
          }
        }
    """.trimIndent()
}
