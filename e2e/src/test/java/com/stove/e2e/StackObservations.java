package com.stove.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ConsumerGroupListing;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.TopicPartitionInfo;
import org.awaitility.Awaitility;

/**
 * 여정이 끝난 뒤 스택에 남은 것을 본다. 여정의 판정이 모두 초록이어도 릴레이가 막혀 있거나 소비자 하나가 재시도를
 * 소진하고 있을 수 있다. 그것은 응답이 아니라 남은 행으로 드러난다.
 *
 * <p>예전에는 앱의 {@code /actuator/metrics}를 읽었는데, 지금 그 경로는 인증 없이 열려 있지 않다. 스택의 DB와
 * 브로커를 직접 본다 — Outbox·격리 표가 있는 스키마를 모두 세고, 소비 그룹의 남은 메시지와 DLT 토픽을 센다.
 */
final class StackObservations {

    private StackObservations() {
    }

    /**
     * 내보낼 이벤트가 남아 있지 않다. 유입이 멈췄으므로 릴레이가 따라잡을 시간만 주면 0이 된다. 0이 되지 않는 것은 느린
     * 것이 아니라 막힌 것이다(브로커 장애, 재시도를 소진한 이벤트, 릴레이 정지).
     */
    static void requireOutboxDrained(LocalStack stack) {
        List<String> schemas = schemasWith(stack, "outbox_event");
        assertThat(schemas).as("Outbox가 있는 스키마").isNotEmpty();
        Awaitility.await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofSeconds(2)).untilAsserted(() -> {
            Map<String, String> stuck = new LinkedHashMap<>();
            for (String schema : schemas) {
                String unsent = stack.sql("SELECT COUNT(*) FROM " + schema + ".outbox_event WHERE status<>'SENT'");
                if (!unsent.equals("0")) {
                    stuck.put(schema, unsent);
                }
            }
            assertThat(stuck).as("여정 뒤에도 나가지 않은 Outbox 이벤트(스키마=건수)").isEmpty();
        });
    }

    /**
     * 모든 소비 그룹이 지금까지 발행된 메시지를 다 읽을 때까지 기다린다. Outbox가 비었다는 것은 보냈다는 뜻이지 받은 쪽이
     * 처리를 끝냈다는 뜻이 아니다 — 이 대기 없이 격리 여부를 보면, 아직 재시도 중인 소비가 테스트가 끝난 뒤에 격리돼도
     * 통과한다.
     */
    static void awaitConsumersCaughtUp() {
        try (Admin admin = Admin.create(Map.<String, Object>of("bootstrap.servers", brokers()))) {
            Awaitility.await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(2)).untilAsserted(() -> {
                Map<String, Long> lagging = new LinkedHashMap<>();
                int inspected = 0;
                for (ConsumerGroupListing group : admin.listConsumerGroups().all().get(15, TimeUnit.SECONDS)) {
                    Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets(group.groupId())
                            .partitionsToOffsetAndMetadata().get(15, TimeUnit.SECONDS);
                    if (committed.isEmpty()) {
                        continue;
                    }
                    inspected++;
                    Map<TopicPartition, OffsetSpec> latest = new LinkedHashMap<>();
                    committed.keySet().forEach(partition -> latest.put(partition, OffsetSpec.latest()));
                    Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends =
                            admin.listOffsets(latest).all().get(15, TimeUnit.SECONDS);
                    long lag = 0;
                    for (Map.Entry<TopicPartition, OffsetAndMetadata> entry : committed.entrySet()) {
                        long position = entry.getValue() == null ? 0 : entry.getValue().offset();
                        lag += Math.max(0, ends.get(entry.getKey()).offset() - position);
                    }
                    if (lag > 0) {
                        lagging.put(group.groupId(), lag);
                    }
                }
                // 그룹을 하나도 못 봤다면 "다 읽었다"가 아니라 "보지 못했다"다.
                assertThat(inspected).as("위치를 기록한 소비 그룹 수").isPositive();
                assertThat(lagging).as("아직 다 읽지 못한 소비 그룹(그룹=남은 메시지 수)").isEmpty();
            });
        }
    }

    /**
     * DLT 토픽으로 넘어간 메시지가 없다. DB가 없는 소비자(웹 BFF·Gateway)는 재시도를 소진하거나 재시도하지 않는 실패를
     * 격리 표가 아니라 {@code <원본 토픽>.DLT}로 보낸다.
     */
    static void requireNothingDeadLettered() {
        try (Admin admin = Admin.create(Map.<String, Object>of("bootstrap.servers", brokers()))) {
            List<String> topics = admin.listTopics().names().get(15, TimeUnit.SECONDS).stream()
                    .filter(name -> name.endsWith(".DLT")).sorted().toList();
            Map<TopicPartition, OffsetSpec> latest = new LinkedHashMap<>();
            for (TopicDescription topic : admin.describeTopics(topics).allTopicNames().get(15, TimeUnit.SECONDS).values()) {
                for (TopicPartitionInfo partition : topic.partitions()) {
                    latest.put(new TopicPartition(topic.name(), partition.partition()), OffsetSpec.latest());
                }
            }
            Map<String, Long> deadLettered = new LinkedHashMap<>();
            admin.listOffsets(latest).all().get(15, TimeUnit.SECONDS).forEach((partition, end) -> {
                if (end.offset() > 0) {
                    deadLettered.merge(partition.topic(), end.offset(), Long::sum);
                }
            });
            assertThat(deadLettered).as("여정 중 DLT로 넘어간 메시지(토픽=건수)").isEmpty();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("DLT 조회가 중단됐다", interrupted);
        } catch (ExecutionException | TimeoutException failure) {
            throw new IllegalStateException("DLT 토픽을 조회하지 못했다", failure);
        }
    }

    private static String brokers() {
        String brokers = System.getProperty("stove.e2e.kafka-brokers", "");
        assertThat(brokers).as("LocalStack이 내어 주는 Kafka 주소").isNotBlank();
        return brokers;
    }

    /** 재시도를 소진해 격리된 소비가 없다. 정상 여정에는 격리될 실패 자체가 없어야 한다. */
    static void requireNothingQuarantined(LocalStack stack) {
        List<String> schemas = schemasWith(stack, "consumer_quarantine");
        assertThat(schemas).as("격리 표가 있는 스키마").isNotEmpty();
        Map<String, String> quarantined = new LinkedHashMap<>();
        for (String schema : schemas) {
            String count = stack.sql("SELECT COUNT(*) FROM " + schema + ".consumer_quarantine");
            if (!count.equals("0")) {
                quarantined.put(schema, count);
            }
        }
        assertThat(quarantined).as("여정 중 격리된 소비(스키마=건수)").isEmpty();
    }

    private static List<String> schemasWith(LocalStack stack, String table) {
        String found = stack.sql("SELECT table_schema FROM information_schema.tables WHERE table_name='" + table
                + "' AND table_schema LIKE 'stove\\_%' ORDER BY table_schema");
        return found.isBlank() ? List.of() : List.of(found.split("\\s+"));
    }
}
