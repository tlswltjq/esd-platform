package com.esd.studio.api

import com.esd.studio.application.FailReleaseRequest
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

// Presentation 레이어. catalog가 "이 출시 요청은 받을 수 없다"고 발행한 거절을 Kafka에서 읽어 Business에 넘긴다.
// HTTP일 때는 catalog의 4xx 응답으로 알았다. Kafka에는 응답이 없어서 거절이 이벤트로 되돌아온다(#422의 7번).
// 본문 변환과 오류 규칙은 ConsumerConfiguration에 있다. 여기서는 Business를 한 번 호출하기만 한다.
// 같은 거절이 두 번 올 수 있다(at-least-once). FailReleaseRequest는 REQUESTED인 요청만 바꿔서 두 번째는 그대로 둔다.
@Component
class ReleaseRejectedConsumer(
    private val failReleaseRequest: FailReleaseRequest,
) {
    @KafkaListener(topics = [TOPIC])
    fun consume(message: ReleaseRejectedMessage) {
        failReleaseRequest.execute(message.releaseRequestId)
    }

    companion object {
        // catalog가 받을 수 없는 출시 요청을 알리는 topic.
        const val TOPIC = "catalog.release-rejected"
    }
}

// catalog가 발행하는 본문. 출시 요청 id가 없으면 Consumer에 닿기 전에 변환에 실패하고, 그 메시지는 넘긴다.
// rejectedAt, reason(INVALID_RELEASE, PRODUCT_CODE_TAKEN)은 쓰지 않아 읽지 않는다. 이유는 catalog의 로그에 남는다.
class ReleaseRejectedMessage(
    val releaseRequestId: String,
)
