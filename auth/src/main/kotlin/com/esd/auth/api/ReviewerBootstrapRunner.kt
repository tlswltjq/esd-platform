package com.esd.auth.api

import com.esd.auth.application.EnsureReviewerAccount
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component

// Presentation 레이어. HTTP 요청 대신 "기동"이 입구다. 설정을 읽어 Business에 넘기기만 한다.
// 여기서 예외가 나가면 서비스가 뜨지 않는다. 설정이 틀린 채로 뜨는 것보다 낫다.
@Component
@EnableConfigurationProperties(ReviewerBootstrapProperties::class)
class ReviewerBootstrapRunner(
    private val properties: ReviewerBootstrapProperties,
    private val ensureReviewerAccount: EnsureReviewerAccount,
) : ApplicationRunner {
    private val logger = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (!properties.isConfigured()) {
            return
        }
        val created = ensureReviewerAccount.execute(properties.loginId, properties.email, properties.password)
        // 비밀번호와 이메일은 로그에 남기지 않는다.
        if (created) {
            logger.info("심사자 계정을 만들었다.")
        } else {
            logger.info("심사자 계정이 이미 있어 그대로 둔다.")
        }
    }
}
