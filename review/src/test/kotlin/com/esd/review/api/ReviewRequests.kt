package com.esd.review.api

import com.esd.review.TestKafka

// studio 대신 심사 요청을 topic studio.review-requested에 발행한다. 테스트들이 함께 쓴다.
object ReviewRequests {
    const val TOPIC = "studio.review-requested"

    // 발행하고 review가 읽을 때까지 기다린다. 넘긴 메시지도 읽은 것으로 센다. key는 실제 studio처럼 프로젝트 id를 쓰지 않아도 된다.
    fun publish(body: String, key: String? = null) {
        TestKafka.publish(TOPIC, key, body)
        check(TestKafka.awaitConsumed(TOPIC)) { "review가 심사 요청을 읽지 않았다" }
    }
}
