package com.stove.payment;

import static com.stove.payment.PaymentFixtures.approved;
import static com.stove.payment.PaymentFixtures.id;
import static com.stove.payment.PaymentFixtures.request;
import static com.stove.payment.RefundFixtures.event;
import static com.stove.payment.RefundFixtures.execution;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stove.common.contract.EventHeaders;
import com.stove.common.contract.EventType;
import com.stove.common.contract.payload.RefundExecutionRequestedEvent;
import com.stove.payment.core.domain.Payment;
import com.stove.payment.core.domain.PaymentRepository;
import com.stove.payment.core.domain.PaymentTraceContext;
import com.stove.payment.core.domain.RefundExecution;
import com.stove.payment.core.domain.RefundExecutionRepository;
import com.stove.payment.core.domain.RefundExecutionRequest;
import com.stove.payment.core.domain.RefundExecutionStatus;
import com.stove.payment.core.service.ReceiveOrderPayment;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.assertj.core.api.SoftAssertions;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 배포 기본 설정(PG 없음, 결정 remove-pg-adapters)의 Payment가 환불 실행 요청을 받은 뒤 환불을 끝내는지 본다.
 * 테스트 기반 클래스가 끄는 것은 Outbox 릴레이·결제 처리 작업자·리스너 자동 시작뿐이고, 환불 관련 설정은 기본값 그대로다.
 */
class RefundStallIntegrationTest extends PaymentDatabaseIntegrationTestBase {
    private static final PaymentTraceContext PARENT = new PaymentTraceContext("00-11111111111111111111111111111111-2222222222222222-01");
    @Autowired ReceiveOrderPayment orderReceipt;
    @Autowired PaymentRepository payments;
    @Autowired RefundExecutionRepository executions;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired PlatformTransactionManager transactions;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired KafkaListenerEndpointRegistry listeners;

    @BeforeEach @AfterEach void clear() {
        listeners.stop();
        jdbc.update("DELETE FROM refund_execution");
        jdbc.update("DELETE FROM payment_order_lifecycle"); jdbc.update("DELETE FROM purchase_payment");
        jdbc.update("DELETE FROM processed_event");
        jdbc.update("DELETE FROM outbox_event");
    }

    @Test
    @Tag("known-defect")
    @DisplayName("[D-063] 환불 실행 요청을 받으면 환불을 확정하고 RefundPaymentConfirmed를 남겨야 한다")
    void aReceivedRefundRequestShouldBeConfirmed() throws Exception {
        Payment paid = paid();
        RefundExecutionRequest input = execution(paid);
        listeners.start();
        send(event(input));

        // 요청 수신까지는 지금도 된다. 여기서 실패하면 결함이 아니라 테스트 준비가 틀린 것이다.
        Awaitility.await().atMost(Duration.ofSeconds(40)).untilAsserted(() ->
                assertThat(executions.findByAttemptId(input.attemptId())).isPresent());

        // 기대: 받은 환불이 확정되고(SUCCEEDED) Order·License가 기다리는 RefundPaymentConfirmed가 Outbox에 남는다.
        // 실제: 환불 실행 포트(RefundCancellationGateway·RefundPaymentLookup)에 구현이 없고 실행 조립이 꺼져 있어
        //       PENDING 행만 남고 이벤트는 0건이다. 받은 요청을 이어 갈 작업자도 없다.
        // 영향: 환불 신청이 Order "환불 진행 중", License "정지"에서 끝나지 않는다. 돈은 돌려주지 않았고 보유권은 묶인다.
        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            RefundExecution stored = executions.findByAttemptId(input.attemptId()).orElseThrow();
            Integer confirmations = jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE event_type=? AND partition_key=?",
                    Integer.class, EventType.REFUND_PAYMENT_CONFIRMED, paid.getOrderNo());
            // 상태와 이벤트 건수를 함께 평가한다. 앞 단언에서 멈추면 실패 기록에 이벤트 건수가 남지 않는다.
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(stored.getStatus()).as("환불 실행 상태").isEqualTo(RefundExecutionStatus.SUCCEEDED);
                soft.assertThat(confirmations).as("RefundPaymentConfirmed Outbox 건수").isEqualTo(1);
            });
        });
    }

    private Payment paid() {
        Payment received = orderReceipt.execute(request(), PARENT);
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            Payment current = payments.lockByPaymentId(received.getPaymentId()).orElseThrow();
            current.confirm(approved(current), id(), Payment.now());
        });
        return payments.findById(received.getId()).orElseThrow();
    }

    private void send(RefundExecutionRequestedEvent event) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(event.topic(), event.partitionKey(), mapper.writeValueAsString(event));
        record.headers().add(EventHeaders.EVENT_ID, event.eventId().getBytes(StandardCharsets.UTF_8));
        record.headers().add(EventHeaders.EVENT_TYPE, event.eventType().getBytes(StandardCharsets.UTF_8));
        record.headers().add(EventHeaders.TRACE_PARENT, PARENT.traceParent().getBytes(StandardCharsets.UTF_8));
        kafka.send(record).get(10, TimeUnit.SECONDS);
    }
}
