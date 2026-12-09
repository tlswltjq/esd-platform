package com.esd.gateway.error

import java.io.InputStream
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpTimeoutException
import java.net.SocketTimeoutException
import org.slf4j.LoggerFactory
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils
import org.springframework.http.MediaType
import org.springframework.http.client.ClientHttpResponse
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.servlet.function.HandlerFilterFunction
import org.springframework.web.servlet.function.HandlerFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse
import tools.jackson.databind.json.JsonMapper

// 뒤 서비스의 오류를 밖으로 내보내기 전에 거치는 일반 정책. 모든 경로에 건다.
//   닿지 못함, 시간 초과  -> 게이트웨이의 502, 504
//   5xx                  -> 본문을 버리고 게이트웨이의 코드로 다시 만든다. 상태 코드만 살린다
//   4xx                  -> 허용한 필드만 남긴다. 약속한 모양이 아니면 상태 코드만 살려 다시 만든다
//   그 밖(2xx, 3xx)      -> 건드리지 않는다
// "이 예외는 409" 같은 도메인별 매핑은 여기에 두지 않는다. 그것은 뒤 서비스의 일이다.
@Component
class UpstreamErrorPolicy(
    private val problems: Problems,
    private val jsonMapper: JsonMapper,
) : HandlerFilterFunction<ServerResponse, ServerResponse> {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun filter(request: ServerRequest, next: HandlerFunction<ServerResponse>): ServerResponse {
        val response = try {
            next.handle(request)
        } catch (e: ResourceAccessException) {
            throw translate(e)
        }

        val status = response.statusCode()
        if (!status.isError) {
            return response
        }

        // 여기부터는 뒤 서비스의 응답을 그대로 내보내지 않는다. 본문을 읽고 연결을 닫는다.
        val upstreamContentType = response.headers().contentType
        val upstreamBody = readAndClose(request)

        if (status.is5xxServerError) {
            log.warn("뒤 서비스가 {}로 답했다", status.value())
            return respond(problems.of(ErrorCode.UPSTREAM_ERROR, status))
        }

        val sanitized = upstreamBody
            ?.takeIf { upstreamContentType != null && MediaType.APPLICATION_PROBLEM_JSON.isCompatibleWith(upstreamContentType) }
            ?.let { parse(it) }
            ?.let { problems.sanitize(it, status) }
        return respond(sanitized ?: problems.of(ErrorCode.UPSTREAM_REJECTED, status))
    }

    private fun respond(problem: ProblemResponse): ServerResponse =
        ServerResponse.status(problem.status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem)

    // 본문이 상한을 넘으면 null이다. 오류 본문은 작아야 한다.
    private fun readAndClose(request: ServerRequest): ByteArray? {
        val clientResponse: ClientHttpResponse? = MvcUtils.getAttribute(request, MvcUtils.CLIENT_RESPONSE_ATTR)
        val body: InputStream? = MvcUtils.getAttribute(request, MvcUtils.CLIENT_RESPONSE_INPUT_STREAM_ATTR)
        try {
            val bytes = body?.readNBytes(MAX_ERROR_BODY_BYTES + 1) ?: return null
            return bytes.takeIf { it.size <= MAX_ERROR_BODY_BYTES }
        } catch (e: Exception) {
            return null
        } finally {
            clientResponse?.close()
        }
    }

    private fun parse(body: ByteArray): Map<*, *>? =
        try {
            jsonMapper.readValue(body, Map::class.java)
        } catch (e: Exception) {
            null
        }

    companion object {
        private const val MAX_ERROR_BODY_BYTES = 16 * 1024

        // 뒤 서비스를 부르다 난 입출력 오류를 게이트웨이의 예외로 바꾼다. 토큰 검사 호출도 같은 규칙을 쓴다.
        // 연결을 맺는 데 걸린 시간 초과는 "닿지 못함"으로 본다.
        fun translate(e: ResourceAccessException): RuntimeException {
            val causes = generateSequence<Throwable>(e) { it.cause }.toList()
            val responseTimedOut = causes.none { it is HttpConnectTimeoutException } &&
                causes.any { it is HttpTimeoutException || it is SocketTimeoutException }
            return if (responseTimedOut) {
                UpstreamTimeoutException("뒤 서비스가 시간 안에 답하지 않았다", e)
            } else {
                UpstreamUnreachableException("뒤 서비스에 닿지 못했다", e)
            }
        }
    }
}
