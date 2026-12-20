package com.esd.studio.api

import com.esd.studio.application.FailReviewRequest
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

// Presentation 레이어. review가 "이 심사 요청은 받을 수 없다"고 발행한 거절을 Kafka에서 읽어 그 심사 요청을 FAILED로 끝낸다.
// HTTP일 때는 review의 4xx 응답으로 알았다. Kafka에는 응답이 없어서 거절이 이벤트로 되돌아온다(#422의 7번).
//
// 같은 거절이 두 번 올 수 있다(at-least-once). FailReviewRequest는 REQUESTED인 요청만 바꿔서 두 번째는 그대로 둔다.
//
// 오류 처리는 ReviewResultConsumer와 같은 규칙이다.
//   읽을 수 없는 본문, 심사 요청 id가 아닌 값, 없거나 이미 끝난 요청 -> error 로그를 남기거나 그대로 두고 넘어간다.
//   그 밖의 예외(DB에 닿지 못함 등)                              -> 밖으로 던진다. 같은 메시지를 다시 읽는다.
@Component
class ReviewRequestRejectedConsumer(
    private val failReviewRequest: FailReviewRequest,
    private val jsonMapper: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = [TOPIC])
    fun consume(record: ConsumerRecord<String, String>) {
        val rawReviewRequestId = try {
            jsonMapper.readTree(record.value()).get("reviewRequestId")?.asString() ?: ""
        } catch (e: JacksonException) {
            log.error("심사 요청의 거절을 넘긴다. 본문을 읽을 수 없다 key={} partition={} offset={}", record.key(), record.partition(), record.offset())
            return
        }
        val failed = failReviewRequest.execute(rawReviewRequestId)
        // 본문은 로그에 남기지 않는다.
        log.warn("review가 심사 요청을 거절했다. reviewRequest={} failed={}", record.key(), failed)
    }

    companion object {
        // review가 받을 수 없는 심사 요청을 알리는 topic.
        const val TOPIC = "review.review-request-rejected"
    }
}
