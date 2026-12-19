package com.esd.payment.api

import com.esd.outbox.OutboxInstantDeliverer
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.time.Duration
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.ContentCachingResponseWrapper

// 테스트에만 있는 filter다. 응답을 내보내기 전에 outbox의 즉시 전달이 끝나기를 기다린다.
// 즉시 전달은 commit 뒤 다른 thread에서 하고 응답은 그것을 기다리지 않는다(OutboxInstantDeliverer).
// 그대로 두면 테스트가 응답을 받은 직후 전달 결과를 확인할 때 아직 전달 중일 수 있다.
// 응답 본문을 붙잡아 두었다가 전달이 끝난 뒤 내보내서, 테스트가 응답을 받으면 그 요청의 즉시 전달은 끝나 있다.
@Component
class AwaitOutboxFilter(
    // filter는 서버가 뜰 때 일찍 만들어진다. 그때 outbox의 bean까지 만들면 가짜 서버의 주소 설정보다 먼저 만들어지므로 늦게 찾는다.
    private val outboxInstantDeliverer: ObjectProvider<OutboxInstantDeliverer>,
) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val held = ContentCachingResponseWrapper(response)
        try {
            filterChain.doFilter(request, held)
        } finally {
            outboxInstantDeliverer.getObject().awaitIdle(Duration.ofSeconds(10))
            held.copyBodyToResponse()
        }
    }
}
