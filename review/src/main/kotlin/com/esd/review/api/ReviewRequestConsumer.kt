package com.esd.review.api

import com.esd.review.application.ReceiveReviewRequest
import com.esd.review.application.RejectReviewRequest
import com.esd.review.domain.InvalidReviewRequestException
import com.esd.review.domain.ReviewSnapshot
import java.time.Instant
import java.time.format.DateTimeParseException
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

// Presentation 레이어. studio가 발행한 심사 요청을 Kafka에서 읽어 심사로 저장한다(consume = 받아서 처리하다).
// HTTP 요청 대신 Kafka 메시지가 들어오는 입구다. 컨트롤러처럼 입력을 읽어 Business를 호출하기만 한다.
//
// 같은 요청이 두 번 올 수 있다(at-least-once). ReceiveReviewRequest가 심사 요청 id에 멱등해서 두 번째는 그대로 둔다.
//
// 오류는 셋으로 나눈다.
//   받을 수 없는 요청(빠진 필드, 읽을 수 없는 값, 규칙에 맞지 않는 id나 값)
//     -> RejectReviewRequest로 거절을 발행한다. HTTP일 때의 4xx 응답 자리다. studio가 읽어 그 심사 요청을 FAILED로 끝낸다.
//        심사 요청 id조차 읽을 수 없으면 알릴 대상이 없어 error 로그만 남기고 넘어간다.
//   읽을 수 없는 본문(JSON이 아님)
//     -> error 로그를 남기고 넘어간다.
//   그 밖의 예외(DB에 닿지 못함 등)
//     -> 밖으로 던진다. 같은 메시지를 간격을 두고 다시 읽는다(KafkaConfiguration의 error handler).
@Component
class ReviewRequestConsumer(
    private val receiveReviewRequest: ReceiveReviewRequest,
    private val rejectReviewRequest: RejectReviewRequest,
    private val jsonMapper: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = [TOPIC])
    fun consume(record: ConsumerRecord<String, String>) {
        val body = try {
            jsonMapper.readTree(record.value())
        } catch (e: JacksonException) {
            log.error("심사 요청을 넘긴다. 본문을 읽을 수 없다 key={} partition={} offset={}", record.key(), record.partition(), record.offset())
            return
        }
        val rawReviewRequestId = body.get("reviewRequestId")?.asString() ?: ""
        try {
            val snapshotNode = body.get("snapshot") ?: return reject(record, rawReviewRequestId, "스냅샷이 없다")
            val received = receiveReviewRequest.execute(
                rawReviewRequestId = rawReviewRequestId,
                requestedAt = Instant.parse(body.get("requestedAt")?.asString() ?: ""),
                snapshot = jsonMapper.treeToValue(snapshotNode, ReviewSnapshot::class.java),
            )
            log.info("심사 요청을 받았다. review={} created={}", received.review.id.value, received.created)
        } catch (e: JacksonException) {
            reject(record, rawReviewRequestId, "스냅샷을 읽을 수 없다")
        } catch (e: DateTimeParseException) {
            reject(record, rawReviewRequestId, "요청 시각을 읽을 수 없다")
        } catch (e: InvalidReviewRequestException) {
            reject(record, rawReviewRequestId, "id나 값이 규칙에 맞지 않는다")
        }
    }

    // 본문은 로그에 남기지 않는다. topic 안의 위치(partition, offset)로 찾는다.
    private fun reject(record: ConsumerRecord<String, String>, rawReviewRequestId: String, reason: String) {
        val published = rejectReviewRequest.execute(rawReviewRequestId)
        log.error(
            "심사 요청을 받지 않는다. {} key={} partition={} offset={} 거절 발행={}",
            reason, record.key(), record.partition(), record.offset(), published,
        )
    }

    companion object {
        // studio가 새 심사 요청을 발행하는 topic.
        const val TOPIC = "studio.review-requested"
    }
}
