package com.esd.studio.api

import com.esd.studio.application.ReceiveReviewResult
import com.esd.studio.domain.InvalidReviewResultException
import com.esd.studio.domain.ReviewAlreadyDecidedException
import com.esd.studio.domain.ReviewRequestNotFoundException
import java.time.Instant
import java.time.format.DateTimeParseException
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

// Presentation 레이어. review가 발행한 심사의 판정 결과를 Kafka에서 읽어 심사 요청에 적는다(consume = 받아서 처리하다).
// HTTP 요청 대신 Kafka 메시지가 들어오는 입구다. 컨트롤러처럼 입력을 읽어 Business를 호출하기만 한다.
//
// 같은 결과가 두 번 올 수 있다(at-least-once). ReceiveReviewResult가 심사 요청 id에 멱등해서 두 번째는 그대로 둔다.
//
// 오류는 둘로 나눈다. order의 PaymentResultConsumer와 같은 규칙이다(#447).
//   받아들일 수 없는 결과(읽을 수 없는 본문, 틀린 값, 없는 심사 요청, 이미 다른 결과가 남은 요청)
//     -> error 로그를 남기고 넘어간다. 다시 읽어도 결과가 같다. review에 되돌려 보내지 않는다.
//   그 밖의 예외(DB에 닿지 못함 등)
//     -> 밖으로 던진다. 같은 메시지를 간격을 두고 다시 읽는다(KafkaConfiguration의 error handler).
//        그동안 그 partition의 뒤 메시지는 기다린다.
@Component
class ReviewResultConsumer(
    private val receiveReviewResult: ReceiveReviewResult,
    private val jsonMapper: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = [TOPIC])
    fun consume(record: ConsumerRecord<String, String>) {
        try {
            val body = jsonMapper.readTree(record.value())
            val reviewRequest = receiveReviewResult.execute(
                rawReviewRequestId = body.get("reviewRequestId")?.asString() ?: "",
                rawStatus = body.get("status")?.asString() ?: "",
                decidedAt = Instant.parse(body.get("decidedAt")?.asString() ?: ""),
                // 반려에만 있다. 승인은 null이다.
                rawRejectionReason = body.get("rejectionReason")?.takeUnless { it.isNull }?.asString(),
            )
            log.info("심사 결과를 적었다. reviewRequest={} status={}", record.key(), reviewRequest.status)
        } catch (e: JacksonException) {
            skip(record, "본문을 읽을 수 없다")
        } catch (e: DateTimeParseException) {
            skip(record, "판정 시각을 읽을 수 없다")
        } catch (e: InvalidReviewResultException) {
            skip(record, "값이 규칙에 맞지 않는다")
        } catch (e: ReviewRequestNotFoundException) {
            skip(record, "없는 심사 요청이다")
        } catch (e: ReviewAlreadyDecidedException) {
            skip(record, "이미 다른 결과가 남은 심사 요청이다")
        }
    }

    // 본문은 로그에 남기지 않는다. topic 안의 위치(partition, offset)로 찾는다.
    private fun skip(record: ConsumerRecord<String, String>, reason: String) {
        log.error("심사 결과를 넘긴다. {} key={} partition={} offset={}", reason, record.key(), record.partition(), record.offset())
    }

    companion object {
        // review가 판정 결과(APPROVED, REJECTED)를 발행하는 topic.
        const val TOPIC = "review.review-decided"
    }
}
