package com.stove.e2e;

import java.util.Map;
import org.apache.kafka.common.TopicPartition;

/**
 * "조용하다"는 판정을 한 번의 깨끗한 확인으로 내리지 않는다.
 *
 * <p>소비 그룹을 차례로 보는 사이에, 이미 본 그룹의 토픽으로 새 메시지가 발행되고 릴레이가 곧바로 {@code SENT}로
 * 바꾸면 그 확인은 깨끗해 보인다 — 새 메시지는 아직 아무도 읽지 않았는데도. 그래서 깨끗한 확인이 연속 두 번이고 그
 * 사이 토픽의 끝 위치가 움직이지 않았을 때만 가라앉았다고 본다. 끝 위치가 같고 두 번 다 모든 그룹이 끝까지 읽었다면
 * 그 사이에 발행된 것도, 읽지 않은 것도 없다.
 */
final class Settling {

    private Map<TopicPartition, Long> lastCleanEnds;

    /** 깨끗하지 않은 확인. 처음부터 다시 센다. */
    void disturbed() {
        lastCleanEnds = null;
    }

    /** 깨끗한 확인과 그때의 끝 위치. 직전 확인도 깨끗했고 끝 위치가 그대로면 가라앉았다. */
    boolean clean(Map<TopicPartition, Long> ends) {
        boolean settled = ends.equals(lastCleanEnds);
        lastCleanEnds = Map.copyOf(ends);
        return settled;
    }
}
