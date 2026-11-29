package com.stove.e2e;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 앱마다 떠 있어야 하는 Kafka 소비 그룹. 각 앱의 {@code @KafkaListener(groupId = ...CONSUMER_GROUP)}와 같다.
 *
 * <p>브로커가 알려 주는 그룹만 보면 아예 합류하지 못했거나 구성원이 내려간 그룹을 "없으니 문제없다"로 읽는다.
 * 그래서 있어야 할 그룹을 여기 적어 두고 그것을 기준으로 본다. 목록이 낡는 것은 {@link StackObservations}가 잡는다 —
 * 여기 없는 그룹이 브로커에 보이면 실패한다.
 *
 * <p>Settlement는 소비를 꺼 두어(결정 settlement-consumption-off) 그룹이 없다.
 */
final class ConsumerGroups {

    private static final Map<StackApp, List<String>> EXPECTED = Map.ofEntries(
            Map.entry(StackApp.AUTH, List.of()),
            Map.entry(StackApp.STUDIO, List.of("studio-project")),
            Map.entry(StackApp.WEB_BFF, List.of("web-bff-account-access")),
            Map.entry(StackApp.GATEWAY, List.of("gateway-account-access")),
            Map.entry(StackApp.REVIEW, List.of("review-project")),
            Map.entry(StackApp.CATALOG, List.of("catalog-project-release")),
            Map.entry(StackApp.STORE, List.of("store-catalog-publication")),
            Map.entry(StackApp.ORDER, List.of("order-payment-result", "order-license-grant",
                    "order-refund-preparation", "order-refund-payment-confirmation", "order-refund-restoration",
                    "order-refund-suspension", "order-approval-correction")),
            Map.entry(StackApp.PAYMENT, List.of("payment-order-request", "payment-order-expiry",
                    "payment-refund-execution")),
            Map.entry(StackApp.LICENSE, List.of("license-paid-order", "license-purchase-refund",
                    "license-suspension", "license-restoration", "license-approval-correction")),
            Map.entry(StackApp.DOWNLOAD, List.of()),
            Map.entry(StackApp.SETTLEMENT, List.of()));

    private ConsumerGroups() {
    }

    /** 이 앱들이 떠 있을 때 있어야 하는 그룹. */
    static List<String> expectedFor(Set<StackApp> apps) {
        List<String> groups = new ArrayList<>();
        for (StackApp app : StackApp.values()) {
            if (apps.contains(app)) {
                groups.addAll(EXPECTED.get(app));
            }
        }
        return groups;
    }

    /** 어느 앱의 것이든 알려진 그룹인가. */
    static boolean known(String group) {
        return EXPECTED.values().stream().anyMatch(groups -> groups.contains(group));
    }
}
