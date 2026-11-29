package com.stove.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.stove.common.contract.Topics;
import java.util.Map;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** 스택 없이 도는 단위 테스트({@code :e2e:test}). */
@Tag("unit")
class SettlingTest {

    private static final TopicPartition ORDER = new TopicPartition(Topics.ORDER, 0);
    private static final TopicPartition LICENSE = new TopicPartition(Topics.LICENSE, 0);

    @Test
    void oneCleanCheckIsNotEnough() {
        Settling settling = new Settling();

        assertThat(settling.clean(Map.of(ORDER, 5L))).isFalse();
        assertThat(settling.clean(Map.of(ORDER, 5L))).isTrue();
    }

    /**
     * 확인 1이 ORDER 그룹을 본 뒤에, 뒤쪽 소비자가 ORDER 토픽으로 새 이벤트를 내보내고 릴레이가 곧바로 발행했다.
     * 확인 1은 ORDER의 끝을 5로 보고 깨끗했다. 확인 2 때는 그 메시지가 이미 소비돼 다시 깨끗하지만 끝이 6이다 —
     * 그 사이에 무언가 지나갔다는 뜻이므로 아직 가라앉지 않았다. 확인 3에서 그대로일 때 통과한다.
     */
    @Test
    void aMessageThatPassedBetweenTwoCleanChecksDelaysTheVerdict() {
        Settling settling = new Settling();

        assertThat(settling.clean(Map.of(ORDER, 5L, LICENSE, 3L))).as("확인 1").isFalse();
        assertThat(settling.clean(Map.of(ORDER, 6L, LICENSE, 3L))).as("확인 2 — 끝 위치가 움직였다").isFalse();
        assertThat(settling.clean(Map.of(ORDER, 6L, LICENSE, 3L))).as("확인 3").isTrue();
    }

    @Test
    void aDisturbedCheckStartsTheCountOver() {
        Settling settling = new Settling();

        settling.clean(Map.of(ORDER, 5L));
        settling.disturbed();

        assertThat(settling.clean(Map.of(ORDER, 5L))).as("깨끗하지 않은 확인 바로 다음").isFalse();
        assertThat(settling.clean(Map.of(ORDER, 5L))).isTrue();
    }
}
