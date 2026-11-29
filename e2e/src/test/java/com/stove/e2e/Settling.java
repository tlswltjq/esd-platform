package com.stove.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.apache.kafka.common.TopicPartition;

/**
 * "조용하다"는 판정을 한 번의 깨끗한 확인으로 내리지 않는다.
 *
 * <p>소비 그룹을 차례로 보는 사이에, 이미 본 그룹의 토픽으로 새 메시지가 발행되고 릴레이가 곧바로 {@code SENT}로
 * 바꾸면 그 확인은 깨끗해 보인다 — 새 메시지는 아직 아무도 읽지 않았는데도. 그래서 깨끗한 확인이 연속 두 번이고 그
 * 사이 토픽의 끝 위치가 움직이지 않았을 때만 가라앉았다고 본다. 끝 위치가 같고 두 번 다 모든 그룹이 끝까지 읽었다면
 * 그 사이에 발행된 것도, 읽지 않은 것도 없다.
 *
 * <p>확인 한 번의 판정 전체가 여기 있다. {@link StackObservations#awaitQuiescent}는 통과할 때까지 {@link #check}를
 * 되풀이해 부를 뿐이다.
 */
final class Settling {

    /** 확인 한 번에 본 것. 맵이 비어 있으면 그 항목은 깨끗하다. */
    record Observation(Map<String, String> unsentBefore, Map<String, String> behind,
                       Map<TopicPartition, Long> ends, Map<String, String> unsentAfter) {

        boolean clean() {
            return unsentBefore.isEmpty() && behind.isEmpty() && unsentAfter.isEmpty();
        }
    }

    /** 스택을 한 번 들여다본다. 볼 수 없으면 던진다. */
    @FunctionalInterface
    interface Probe {
        Observation observe() throws Exception;
    }

    private Map<TopicPartition, Long> lastCleanEnds;

    /**
     * 한 번 확인한다. 가라앉지 않았으면 이유와 함께 {@link AssertionError}를 던진다. 들여다보다 실패했거나 깨끗하지
     * 않았으면 연속 횟수를 처음부터 다시 센다 — 그 확인은 "깨끗했다"고 말할 수 없기 때문이다.
     */
    void check(Probe probe) throws Exception {
        Observation observation;
        try {
            observation = probe.observe();
        } catch (Exception | AssertionError failure) {
            lastCleanEnds = null;
            throw failure;
        }
        if (!observation.clean()) {
            lastCleanEnds = null;
        }
        assertThat(observation.unsentBefore()).as("나가지 않은 Outbox 이벤트(스키마=건수)").isEmpty();
        assertThat(observation.behind()).as("다 읽지 못했거나 확인할 수 없는 소비 그룹(그룹=사유)").isEmpty();
        assertThat(observation.unsentAfter()).as("소비 중에 새로 생겨 아직 나가지 않은 Outbox 이벤트(스키마=건수)").isEmpty();
        boolean settled = observation.ends().equals(lastCleanEnds);
        lastCleanEnds = Map.copyOf(observation.ends());
        assertThat(settled).as("직전 확인도 깨끗했고 그 뒤로 토픽의 끝 위치가 그대로다").isTrue();
    }
}
