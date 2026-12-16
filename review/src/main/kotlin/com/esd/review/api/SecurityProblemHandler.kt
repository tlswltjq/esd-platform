package com.esd.review.api

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Security가 거절한 요청에 답한다. 컨트롤러에 닿기 전이라 ApiExceptionHandler가 잡지 못해서 따로 둔다.
//   누구인지 확인하지 못했다(토큰이 없거나 틀렸다)  -> 401 REVIEW-001
//   누구인지는 알지만 이 경로를 쓸 수 없다          -> 403 REVIEW-002
// 본문의 모양은 다른 오류와 같다(RFC 9457). 왜 거절했는지는 싣지 않는다.
@Component
class SecurityProblemHandler(
    private val problems: Problems,
    private val jsonMapper: JsonMapper,
) : AuthenticationEntryPoint, AccessDeniedHandler {
    override fun commence(request: HttpServletRequest, response: HttpServletResponse, authException: AuthenticationException) {
        write(response, ErrorCode.UNAUTHENTICATED)
    }

    override fun handle(request: HttpServletRequest, response: HttpServletResponse, accessDeniedException: AccessDeniedException) {
        write(response, ErrorCode.FORBIDDEN)
    }

    private fun write(response: HttpServletResponse, errorCode: ErrorCode) {
        response.status = errorCode.status.value()
        response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        jsonMapper.writeValue(response.outputStream, problems.body(errorCode))
    }
}
