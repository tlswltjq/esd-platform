package com.stove.e2e;

import com.stove.common.contract.Topics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 앱마다 떠 있어야 하는 Kafka 소비 그룹과 그 그룹이 읽는 토픽. 각 앱의
 * {@code @KafkaListener(topics = ..., groupId = ...CONSUMER_GROUP)}와 같다.
 *
 * <p>브로커가 알려 주는 그룹과 할당만 보면, 아예 합류하지 못했거나 구성원이 내려간 그룹, 구독에서 빠진 토픽을
 * "없으니 문제없다"로 읽는다. 그래서 있어야 할 것을 여기 적어 두고 그것을 기준으로 본다. 목록이 낡는 것은
 * {@link StackObservations}가 잡는다 — 여기 없는 그룹이 브로커에 보이면 실패한다.
 *
 * <p>Settlement는 소비를 꺼 두어(결정 settlement-consumption-off) 그룹이 없다.
 */
final class ConsumerGroups {

    private static final Map<StackApp, Map<String, List<String>>> EXPECTED = Map.ofEntries(
            Map.entry(StackApp.AUTH, Map.of()),
            Map.entry(StackApp.STUDIO, Map.of("studio-project", List.of(Topics.REVIEW, Topics.RELEASE))),
            Map.entry(StackApp.WEB_BFF, Map.of("web-bff-account-access", List.of(Topics.AUTH))),
            Map.entry(StackApp.GATEWAY, Map.of("gateway-account-access", List.of(Topics.AUTH))),
            Map.entry(StackApp.REVIEW, Map.of("review-project", List.of(Topics.STUDIO))),
            Map.entry(StackApp.CATALOG, Map.of("catalog-project-release", List.of(Topics.STUDIO))),
            Map.entry(StackApp.STORE, Map.of("store-catalog-publication", List.of(Topics.CATALOG))),
            Map.entry(StackApp.ORDER, Map.of(
                    "order-payment-result", List.of(Topics.PAYMENT),
                    "order-license-grant", List.of(Topics.LICENSE),
                    "order-refund-preparation", List.of(Topics.PAYMENT),
                    "order-refund-payment-confirmation", List.of(Topics.PAYMENT),
                    "order-refund-restoration", List.of(Topics.PAYMENT, Topics.LICENSE),
                    "order-refund-suspension", List.of(Topics.LICENSE),
                    "order-approval-correction", List.of(Topics.LICENSE))),
            Map.entry(StackApp.PAYMENT, Map.of(
                    "payment-order-request", List.of(Topics.ORDER),
                    "payment-order-expiry", List.of(Topics.ORDER),
                    "payment-refund-execution", List.of(Topics.ORDER))),
            Map.entry(StackApp.LICENSE, Map.of(
                    "license-paid-order", List.of(Topics.ORDER),
                    "license-purchase-refund", List.of(Topics.ORDER),
                    "license-suspension", List.of(Topics.ORDER),
                    "license-restoration", List.of(Topics.ORDER),
                    "license-approval-correction", List.of(Topics.ORDER))),
            Map.entry(StackApp.DOWNLOAD, Map.of()),
            Map.entry(StackApp.SETTLEMENT, Map.of()));

    private ConsumerGroups() {
    }

    /** 이 앱들이 떠 있을 때 있어야 하는 그룹과 그 그룹이 읽는 토픽. */
    static Map<String, List<String>> expectedFor(Set<StackApp> apps) {
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (StackApp app : StackApp.values()) {
            if (apps.contains(app)) {
                EXPECTED.get(app).entrySet().stream().sorted(Map.Entry.comparingByKey())
                        .forEach(entry -> groups.put(entry.getKey(), entry.getValue()));
            }
        }
        return groups;
    }

    /** 어느 앱의 것이든 알려진 그룹인가. */
    static boolean known(String group) {
        return EXPECTED.values().stream().anyMatch(groups -> groups.containsKey(group));
    }
}
