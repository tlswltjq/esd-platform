package com.esd.studio.domain

import com.esd.outbox.OutboxListener
import com.esd.outbox.OutboxMessage
import java.time.Instant
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. outbox의 전달 결과를 듣고(listen) 출시 요청의 상태를 바꾼다.
// 심사 요청은 Kafka로 발행해서 여기서 할 일이 없다. 거절은 이벤트로 되돌아온다(ReviewRequestRejectedConsumer).
// outbox library의 OutboxListener를 구현한다. outbox 행에 결과를 적는 것과 같은 트랜잭션 안에서 호출된다.
// 그래서 "catalog에는 전달됐는데 출시 요청은 REQUESTED"인 채로 커밋되지 않는다.
// 상태를 바꾸는 일 자체는 ReleaseRequestCloser가 한다.
@Component
class OutboxResultListener(
    private val releaseRequestCloser: ReleaseRequestCloser,
    private val jsonMapper: JsonMapper,
) : OutboxListener {
    // 전달에 성공했다. 출시 요청은 COMPLETED로 바꾼다. reply는 catalog가 정한 releasedAt이다(HttpReleaseRequestSender가 돌려준다).
    override fun delivered(message: OutboxMessage, reply: String?) {
        if (message.type == OutboxType.RELEASE_REQUEST.name) {
            val releasedAt = reply?.let { Instant.parse(it) } ?: throw IllegalStateException("releasedAt이 없다")
            releaseRequestCloser.complete(ReleaseRequestId(idIn(message, "releaseRequestId")), releasedAt)
        }
    }

    // catalog가 4xx로 거절했다. 다시 전달하지 않으므로 그 요청을 FAILED로 끝낸다.
    override fun rejected(message: OutboxMessage, status: Int) {
        if (message.type == OutboxType.RELEASE_REQUEST.name) {
            releaseRequestCloser.fail(ReleaseRequestId(idIn(message, "releaseRequestId")))
        }
    }

    // payload(JSON)에서 그 이름의 id를 읽는다. 없으면 흐름이 잘못된 것이라 예외다.
    private fun idIn(message: OutboxMessage, name: String): String =
        jsonMapper.readTree(message.payload).get(name)?.asString() ?: throw IllegalStateException("payload에 $name 이 없다")
}
