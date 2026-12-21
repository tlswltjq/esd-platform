package com.esd.catalog.api

import com.esd.catalog.application.ReceiveRelease
import com.esd.catalog.domain.ReleaseSnapshot
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.core.JsonParser
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ValueDeserializer
import tools.jackson.databind.annotation.JsonDeserialize

// Presentation 레이어. studio가 발행한 출시 요청을 Kafka에서 읽어 Business에 넘긴다(consume = 받아서 처리하다).
// HTTP 요청 대신 Kafka 메시지가 들어오는 입구다. 컨트롤러처럼 Business를 한 번 호출하기만 한다.
//   본문(JSON)을 ReleaseRequestMessage로 바꾸는 일 -> Kafka의 message converter(ConsumerConfiguration). 컨트롤러의 @RequestBody 자리다.
//   넘길지 다시 읽을지 정하는 일                -> error handler(ConsumerConfiguration). 컨트롤러의 ApiExceptionHandler 자리다.
// 받을 수 없는 요청을 거절하는 것은 업무 흐름이라 여기에 없다. ReceiveRelease가 한다.
// 같은 요청이 두 번 올 수 있다(at-least-once). ReceiveRelease가 출시 요청 id에 멱등해서 두 번째는 그대로 둔다.
@Component
class ReleaseRequestConsumer(
    private val receiveRelease: ReceiveRelease,
) {
    @KafkaListener(topics = [TOPIC])
    fun consume(message: ReleaseRequestMessage) {
        receiveRelease.execute(message.releaseRequestId, message.snapshot?.toSnapshot())
    }

    companion object {
        // studio가 출시 요청을 발행하는 topic. key는 프로젝트 id라 한 프로젝트의 출시는 발행한 순서대로 온다.
        const val TOPIC = "studio.release-requested"
    }
}

// studio가 발행하는 본문. 필드를 모두 null 가능으로 받는다. 빠진 필드가 있어도 변환에 실패하지 않게 해서,
// "받을 수 없는 요청"을 넘기지 않고 Business가 거절할 수 있게 한다.
// snapshot은 안의 type이 틀려도 변환에 실패하지 않는다(ReleaseSnapshotMessageDeserializer). 요청 id를 읽을 수 있으면 거절할 수 있어야 하기 때문이다(#466).
// 본문이 JSON이 아니거나 요청 id의 type이 틀리면 변환에 실패하고 그 메시지는 넘긴다(dead letter topic).
class ReleaseRequestMessage(
    // studio가 만든 출시 요청 id(rel_). catalog도 이 값을 출시의 id로 쓴다.
    val releaseRequestId: String?,
    // 승인된 심사 요청의 스냅샷.
    @param:JsonDeserialize(using = ReleaseSnapshotMessageDeserializer::class)
    val snapshot: ReleaseSnapshotMessage?,
)

// 본문의 snapshot. ReleaseSnapshot과 필드가 같고 모두 null 가능이다.
class ReleaseSnapshotMessage(
    val projectId: String?,
    val productCode: String?,
    val ownerId: String?,
    val contentVersion: Long?,
    val title: String?,
    val shortDescription: String?,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String?,
    val price: Long?,
    val currency: String?,
    val genres: List<String>?,
    val buildId: String?,
    val buildVersion: String?,
    val buildFileName: String?,
    val buildFileSize: Long?,
    val buildChecksum: String?,
) {
    // 있어야 하는 필드가 하나라도 빠졌으면 null이다. thumbnailUrl과 videoUrl만 없어도 된다.
    fun toSnapshot(): ReleaseSnapshot? = ReleaseSnapshot(
        projectId = projectId ?: return null,
        productCode = productCode ?: return null,
        ownerId = ownerId ?: return null,
        contentVersion = contentVersion ?: return null,
        title = title ?: return null,
        shortDescription = shortDescription ?: return null,
        thumbnailUrl = thumbnailUrl,
        videoUrl = videoUrl,
        content = content ?: return null,
        price = price ?: return null,
        currency = currency ?: return null,
        genres = genres ?: return null,
        buildId = buildId ?: return null,
        buildVersion = buildVersion ?: return null,
        buildFileName = buildFileName ?: return null,
        buildFileSize = buildFileSize ?: return null,
        buildChecksum = buildChecksum ?: return null,
    )
}

// 본문의 snapshot을 읽는다(deserializer = JSON을 객체로 바꾸는 것). message converter가 본문을 바꿀 때 이 필드에만 쓴다.
// 먼저 type을 정하지 않은 JSON tree로 읽고, 필드마다 JSON의 type을 확인한 뒤 ReleaseSnapshotMessage로 바꾼다.
// type이 다른 필드가 하나라도 있으면 예외를 내지 않고 null을 돌려준다. 그러면 빠진 snapshot과 같아져서 Business가 그 요청을 거절한다.
// type은 엄격하게 본다. Jackson은 기본으로 "3"을 숫자 3으로, 숫자 1을 문자열 "1"로 바꿔 주는데, 여기서는 받지 않는다.
// 보낸 쪽의 형식이 어긋난 것을 조용히 받아들이지 않으려는 것이다.
class ReleaseSnapshotMessageDeserializer : ValueDeserializer<ReleaseSnapshotMessage?>() {
    override fun deserialize(parser: JsonParser, context: DeserializationContext): ReleaseSnapshotMessage? {
        val tree = context.readTree(parser)
        if (!tree.isObject || !hasExpectedTypes(tree)) {
            return null
        }
        return try {
            context.readTreeAsValue(tree, ReleaseSnapshotMessage::class.java)
        } catch (e: JacksonException) {
            null
        }
    }

    // 있는 필드의 type이 맞는가. 없거나 null인 필드는 여기서 보지 않는다(빠진 값은 toSnapshot이 가른다).
    private fun hasExpectedTypes(tree: JsonNode): Boolean =
        tree.properties().all { (name, value) ->
            when {
                value.isNull -> true
                name in INTEGERS -> value.isIntegralNumber
                name == "genres" -> value.isArray && value.all { it.isString }
                name in STRINGS -> value.isString
                // 모르는 필드는 읽지 않으므로 무엇이 와도 된다.
                else -> true
            }
        }

    private companion object {
        val INTEGERS = setOf("contentVersion", "price", "buildFileSize")
        val STRINGS = setOf(
            "projectId", "productCode", "ownerId", "title", "shortDescription", "thumbnailUrl", "videoUrl", "content",
            "currency", "buildId", "buildVersion", "buildFileName", "buildChecksum",
        )
    }
}
