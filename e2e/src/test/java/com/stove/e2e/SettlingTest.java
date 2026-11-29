package com.stove.e2e;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stove.common.contract.Topics;
import com.stove.e2e.Settling.Observation;
import java.util.Map;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** 스택 없이 도는 단위 테스트({@code :e2e:test}). 확인 한 번의 판정({@link Settling#check})을 관측을 바꿔 가며 본다. */
@Tag("unit")
class SettlingTest {

    private static final TopicPartition ORDER = new TopicPartition(Topics.ORDER, 0);
    private static final TopicPartition LICENSE = new TopicPartition(Topics.LICENSE, 0);

    @Test
    void oneCleanCheckIsNotEnough() {
        Settling settling = new Settling();

        assertThatThrownBy(() -> settling.check(() -> clean(Map.of(ORDER, 5L))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("직전 확인도 깨끗했고");
        assertThatCode(() -> settling.check(() -> clean(Map.of(ORDER, 5L)))).doesNotThrowAnyException();
    }

    /**
     * 확인 1이 ORDER 그룹을 본 뒤에, 뒤쪽 소비자가 ORDER 토픽으로 새 이벤트를 내보내고 릴레이가 곧바로 발행했다.
     * 확인 1은 ORDER의 끝을 5로 보고 깨끗했다. 확인 2 때는 그 메시지가 이미 소비돼 다시 깨끗하지만 끝이 6이다 —
     * 그 사이에 무언가 지나갔다는 뜻이므로 아직 가라앉지 않았다. 확인 3에서 그대로일 때 통과한다.
     */
    @Test
    void aMessageThatPassedBetweenTwoCleanChecksDelaysTheVerdict() {
        Settling settling = new Settling();

        assertThatThrownBy(() -> settling.check(() -> clean(Map.of(ORDER, 5L, LICENSE, 3L))))
                .as("확인 1").isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> settling.check(() -> clean(Map.of(ORDER, 6L, LICENSE, 3L))))
                .as("확인 2 — 끝 위치가 움직였다").isInstanceOf(AssertionError.class)
                .hasMessageContaining("토픽의 끝 위치가 그대로다");
        assertThatCode(() -> settling.check(() -> clean(Map.of(ORDER, 6L, LICENSE, 3L))))
                .as("확인 3").doesNotThrowAnyException();
    }

    @Test
    void aCheckThatFoundSomethingStartsTheCountOver() {
        Map<TopicPartition, Long> ends = Map.of(ORDER, 5L);
        for (Observation dirty : new Observation[] {
                new Observation(Map.of("stove_order", "1"), Map.of(), ends, Map.of()),
                new Observation(Map.of(), Map.of("license-paid-order", "남은 메시지 1건"), ends, Map.of()),
                new Observation(Map.of(), Map.of(), ends, Map.of("stove_license", "1"))}) {
            Settling settling = new Settling();
            assertThatThrownBy(() -> settling.check(() -> clean(ends))).isInstanceOf(AssertionError.class);

            assertThatThrownBy(() -> settling.check(() -> dirty)).as(dirty.toString()).isInstanceOf(AssertionError.class);

            assertThatThrownBy(() -> settling.check(() -> clean(ends)))
                    .as("깨끗하지 않은 확인 바로 다음 — 끝 위치가 같아도 아직이다").isInstanceOf(AssertionError.class)
                    .hasMessageContaining("직전 확인도 깨끗했고");
            assertThatCode(() -> settling.check(() -> clean(ends))).doesNotThrowAnyException();
        }
    }

    /** 들여다보다 실패한 확인(목록에 없는 그룹이 잠깐 보였다, 브로커가 답하지 않았다)은 깨끗한 확인이 아니다. */
    @Test
    void aCheckThatCouldNotLookStartsTheCountOver() {
        Map<TopicPartition, Long> ends = Map.of(ORDER, 5L);
        for (Throwable failure : new Throwable[] {new AssertionError("목록에 없는 소비 그룹"), new IllegalStateException("브로커 무응답")}) {
            Settling settling = new Settling();
            assertThatThrownBy(() -> settling.check(() -> clean(ends))).isInstanceOf(AssertionError.class);

            assertThatThrownBy(() -> settling.check(() -> {
                if (failure instanceof AssertionError error) {
                    throw error;
                }
                throw (IllegalStateException) failure;
            })).isSameAs(failure);

            assertThatThrownBy(() -> settling.check(() -> clean(ends)))
                    .as("볼 수 없었던 확인 바로 다음").isInstanceOf(AssertionError.class)
                    .hasMessageContaining("직전 확인도 깨끗했고");
            assertThatCode(() -> settling.check(() -> clean(ends))).doesNotThrowAnyException();
        }
    }

    private static Observation clean(Map<TopicPartition, Long> ends) {
        return new Observation(Map.of(), Map.of(), ends, Map.of());
    }
}
