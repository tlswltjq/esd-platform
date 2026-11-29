package com.stove.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.ConsumerGroupListing;
import org.apache.kafka.clients.admin.ListOffsetsResult;
import org.apache.kafka.clients.admin.MemberDescription;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.ConsumerGroupState;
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
     * 스택이 조용해질 때까지 기다린다: 내보낼 이벤트가 남아 있지 않고, 있어야 할 소비 그룹이 모두 발행된 메시지를 다
     * 읽었고, 그 상태가 다음 확인까지 그대로다.
     *
     * <p>Outbox가 비었다는 것은 보냈다는 뜻이지 받은 쪽이 처리를 끝냈다는 뜻이 아니다. 받은 쪽이 처리하며 새 이벤트를
     * 내보내기도 한다(연쇄 발행). 그룹을 차례로 보는 사이에 새 메시지가 발행돼 곧바로 {@code SENT}가 되면 한 번의
     * 확인은 그것을 놓친다. 그래서 깨끗한 확인이 <b>연속 두 번</b>이고 그 사이 토픽의 끝 위치가 움직이지 않았을 때만
     * 통과한다 — 끝 위치가 같고 모든 그룹이 끝까지 읽었다면 그 사이에 발행된 것도, 읽지 않은 것도 없다.
     *
     * <p>끝내 통과하지 못하는 것은 느린 것이 아니라 막힌 것이다(브로커 장애, 재시도를 소진한 이벤트, 릴레이 정지,
     * 멈추거나 합류하지 못한 소비).
     */
    static void awaitQuiescent(LocalStack stack) {
        List<String> schemas = schemasWith(stack, "outbox_event");
        assertThat(schemas).as("Outbox가 있는 스키마").isNotEmpty();
        Map<String, List<String>> expected = ConsumerGroups.expectedFor(stack.apps());
        assertThat(expected).as("떠 있는 앱이 가져야 할 소비 그룹").isNotEmpty();
        Settling settling = new Settling();
        try (Admin admin = Admin.create(Map.<String, Object>of("bootstrap.servers", brokers()))) {
            Awaitility.await().atMost(Duration.ofSeconds(120)).pollInterval(Duration.ofSeconds(2)).untilAsserted(() -> {
                Map<String, String> unsentBefore = unsent(stack, schemas);
                Consumption consumption = consumption(admin, expected);
                Map<String, String> unsentAfter = unsent(stack, schemas);
                if (!unsentBefore.isEmpty() || !consumption.behind().isEmpty() || !unsentAfter.isEmpty()) {
                    settling.disturbed();
                }
                assertThat(unsentBefore).as("나가지 않은 Outbox 이벤트(스키마=건수)").isEmpty();
                assertThat(consumption.behind()).as("다 읽지 못했거나 확인할 수 없는 소비 그룹(그룹=사유)").isEmpty();
                assertThat(unsentAfter).as("소비 중에 새로 생겨 아직 나가지 않은 Outbox 이벤트(스키마=건수)").isEmpty();
                assertThat(settling.clean(consumption.ends()))
                        .as("직전 확인도 깨끗했고 그 뒤로 토픽의 끝 위치가 그대로다").isTrue();
            });
        }
    }

    /** 그룹별 문제(없으면 빈 맵)와, 그 그룹들이 읽는 파티션의 끝 위치. */
    private record Consumption(Map<String, String> behind, Map<TopicPartition, Long> ends) {
    }

    private static Map<String, String> unsent(LocalStack stack, List<String> schemas) {
        Map<String, String> stuck = new LinkedHashMap<>();
        for (String schema : schemas) {
            String count = stack.sql("SELECT COUNT(*) FROM " + schema + ".outbox_event WHERE status<>'SENT'");
            if (!count.equals("0")) {
                stuck.put(schema, count);
            }
        }
        return stuck;
    }

    /**
     * 있어야 할 그룹마다, 읽어야 할 토픽을 다 읽었는지 본다. 그룹이 브로커에 없거나, 구성원이 없거나, 재조정 중이거나,
     * 읽어야 할 토픽의 파티션을 맡고 있지 않으면 "확인할 수 없다"로 적는다 — 그런 것을 건너뛰면 미처리 메시지가 있어도
     * 통과한다. 위치를 한 번도 기록하지 못한 파티션은 처음부터 다 남은 것이다(앱은 {@code earliest}부터 읽는다).
     * 아직 만들어지지 않은 토픽은 읽을 것이 없으므로 세지 않는다.
     */
    private static Consumption consumption(Admin admin, Map<String, List<String>> expected)
            throws InterruptedException, ExecutionException, TimeoutException {
        List<String> listed = admin.listConsumerGroups().all().get(15, TimeUnit.SECONDS).stream()
                .map(ConsumerGroupListing::groupId).sorted().toList();
        // 목록(ConsumerGroups)이 낡으면 새 그룹을 보지 않게 된다. 조용히 넘어가지 않는다.
        assertThat(listed.stream().filter(group -> !ConsumerGroups.known(group)).toList())
                .as("ConsumerGroups에 없는 소비 그룹 — 앱에 리스너가 생겼다면 목록에 더한다").isEmpty();
        Set<String> existing = admin.listTopics().names().get(15, TimeUnit.SECONDS);
        List<String> topics = expected.values().stream().flatMap(List::stream).distinct()
                .filter(existing::contains).toList();
        Map<String, List<TopicPartition>> partitions = new LinkedHashMap<>();
        for (TopicDescription topic : admin.describeTopics(topics).allTopicNames().get(15, TimeUnit.SECONDS).values()) {
            partitions.put(topic.name(), topic.partitions().stream()
                    .map(partition -> new TopicPartition(topic.name(), partition.partition())).toList());
        }
        Map<String, String> behind = new LinkedHashMap<>();
        Map<TopicPartition, Long> allEnds = new TreeMap<>(
                Comparator.comparing(TopicPartition::topic).thenComparing(TopicPartition::partition));
        List<String> present = expected.keySet().stream().filter(listed::contains).toList();
        expected.keySet().stream().filter(group -> !listed.contains(group))
                .forEach(group -> behind.put(group, "브로커에 없다(합류하지 못했다)"));
        Map<String, ConsumerGroupDescription> described =
                admin.describeConsumerGroups(present).all().get(15, TimeUnit.SECONDS);
        for (String group : present) {
            ConsumerGroupDescription description = described.get(group);
            Set<TopicPartition> assigned = new HashSet<>();
            for (MemberDescription member : description.members()) {
                assigned.addAll(member.assignment().topicPartitions());
            }
            if (description.state() != ConsumerGroupState.STABLE || assigned.isEmpty()) {
                behind.put(group, "구성원이 파티션을 맡고 있지 않다(상태 " + description.state() + ")");
                continue;
            }
            Map<TopicPartition, Long> positions = new LinkedHashMap<>();
            List<TopicPartition> unassigned = new ArrayList<>();
            for (String topic : expected.get(group)) {
                for (TopicPartition partition : partitions.getOrDefault(topic, List.of())) {
                    positions.put(partition, 0L);
                    if (!assigned.contains(partition)) {
                        unassigned.add(partition);
                    }
                }
            }
            if (!unassigned.isEmpty()) {
                behind.put(group, "읽어야 할 파티션을 맡고 있지 않다 " + unassigned);
                continue;
            }
            assigned.forEach(partition -> positions.putIfAbsent(partition, 0L));
            Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets(group)
                    .partitionsToOffsetAndMetadata().get(15, TimeUnit.SECONDS);
            committed.forEach((partition, offset) -> positions.put(partition, offset == null ? 0L : offset.offset()));
            Map<TopicPartition, OffsetSpec> latest = new LinkedHashMap<>();
            positions.keySet().forEach(partition -> latest.put(partition, OffsetSpec.latest()));
            Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends =
                    admin.listOffsets(latest).all().get(15, TimeUnit.SECONDS);
            long lag = 0;
            for (Map.Entry<TopicPartition, Long> position : positions.entrySet()) {
                long end = ends.get(position.getKey()).offset();
                allEnds.merge(position.getKey(), end, Math::max);
                lag += Math.max(0, end - position.getValue());
            }
            if (lag > 0) {
                behind.put(group, "남은 메시지 " + lag + "건");
            }
        }
        return new Consumption(behind, allEnds);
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
