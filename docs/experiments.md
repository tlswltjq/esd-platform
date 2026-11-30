# 실험 기록

[문서 목록](README.md) · [결함 기록](defects.md) · [테스트 전략](testing.md) · [아키텍처](architecture.md)

성능·장애 주입·중단 복구·추적·이미지 빌드 실험을 한곳에 모은다. 실험마다 **질문 → 조건 → 결과 → 해석·한계 → 원문** 순서로 적는다. 수치는 원문을 그대로 옮겼고, 회차별 원자료·서사·실패 경위는 원문 고정 링크(`0cc225bf`)에 남아 있다.

**시점 구분이 가장 중요하다.** E1~E9는 **재작성(2026-10) 전 구현**에서 수행했다. 당시 주문·결제 API(`prepare`/`callback`), 보상 환불, `scripts/perf`·`scripts/chaos` 도구는 현재 코드에 없다. 그 수치를 현재 스택의 처리 용량이나 현재 동작의 근거로 일반화하지 않는다. 정리 전 도구는 [정리 전 소스](https://github.com/tlswltjq/esd-platform/blob/e32750ffc95dee1fe5b59b2e248859f84aa77154/scripts/)에서, 현재 검증은 [tools/verification](../tools/verification/README.md)에서 찾는다. E10·E11은 재작성 완료 모듈에서 수행했다.

| ID | 실험 | 시점·환경 | 구현 시점 |
|---|---|---|---|
| [E1](#relay-laptop) | Outbox 릴레이 처리량 개선 | 2026-08, macOS 노트북 8GB | 재작성 전 |
| [E2](#relay-oci) | 같은 개선의 OCI 재측정·비용 모델 | 2026-08, OCI Ampere A1 | 재작성 전 |
| [E3](#poll-interval) | 폴링 간격 1000 → 200ms | 2026-08-13 | 재작성 전 |
| [E4](#http-relay) | HTTP 쓰기 경로와 릴레이 ON/OFF | 2026-08, 노트북(무효) → OCI | 재작성 전 |
| [E5](#consumer) | 받는 쪽: 랙 관측과 `listener.concurrency` 1 ↔ 3 | 2026-08, OCI·Intel 데스크톱 | 재작성 전 |
| [E6](#isolation-ab) | 격리 수준 RR/RC와 주문 쓰기 지연 | 2026-09-14, OCI | 재작성 전 (`1a182b8`) |
| [E7](#kafka-auto-instrumentation) | Kafka 자동 계측 트레이스 | 2026-08-21, OCI | 재작성 전 |
| [E8](#chaos) | 부하 중 장애 주입 (오환불·복구·가격 창·알람) | 2026-08-15~16, Intel 데스크톱 | 재작성 전 |
| [E9](#resilience) | 중단·복구 시나리오 R-01~R-08 | 2026-08-17, OCI | 재작성 전 |
| [E10](#tempo) | Tempo 분산 추적 도입·Payment 추적 복원 | 2026-10-24, 로컬 OrbStack | 재작성 후 (`d7fc8d4`) |
| [E11](#jib-oci) | Dockerfile vs Jib 이미지 빌드·실행 | 2026-10-19, OCI Ampere A1 | 재작성 후 (`2ccad87`) |
| [E12](#messaging-comparison) | 메시징 기술 비교: Kafka·RabbitMQ·Redis Streams·브로커 없음 (평시 부하) | 2026-11-17, OCI Ampere A1 | 재작성 후 (`8b8260fa`) |
| [E13](#kafka-baseline) | Kafka 단일 구현의 성능·안정성 기준선(지표·벤치마크 계약·측정 결과) | 2026-11-26~28, OCI Ampere A1 4코어·23GB | Kafka 단일 구현 후 (결정 227) |

<a id="measuring"></a>

## 공통 측정 원칙

재작성 전 실험들이 저지른 실수에서 나온 규칙이다. 새 실험도 이 순서를 따른다. 규칙마다 출처 실험을 붙였다. 원문: [measuring.md](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/measuring.md)

| # | 규칙 | 출처 |
|---|---|---|
| 1 | 비교 전에 **대조군이 다른 숫자를 내는지** 확인한다(예: 릴레이 OFF의 `pending` = 생성 주문 수). A → B → A로 누적 효과를 배제한다 | E4 노트북 회차 무효 |
| 2 | "실패가 없다"와 "부하가 걸렸다"를 구분한다. k6 `checks: rate>0.99`·`dropped_iterations: count<1`, 처리량은 도착률 기반(지연을 재는 시나리오는 VU 기반) | E4·E5 |
| 3 | 판정 지표를 **측정 대상 밖**에서 가져온다(랙은 브로커 오프셋). 모르는 값을 0으로 적지 않는다(`unknown_partitions`) | [D-026](defects.md#d-026) |
| 4 | 한계선 찾기(계단식 20→400 RPS)와 비교(한계선 절반 이하 고정 부하)를 분리한다 | E4·E5 |
| 5 | **압박 증거**를 같이 찍는다. 포화도는 "꽉 찼나"가 아니라 "기다렸나"(`pool_pending`)로 잰다 | E5 13-2 |
| 6 | 조건마다 동일한 초기 상태(DB·큐·캐시·오프셋). 사후(`env.txt` 시작 랙)와 사전(리셋 직후 랙 > 100, 부하 직전 랙 > 500이면 중단) 확인을 둘 다 둔다. 초기화 명령의 종료 코드는 증거가 아니다 | E5 13-8·14-6 |
| 7 | 조건이 **실제로 걸렸는지** 매 회차 전 앱의 환경과 `/actuator/env` 바인딩 소스로 확인한다 | E2 JDBC 배치 |
| 8 | 환경을 결과와 같은 폴더에 남긴다. 같은 개선이 노트북 ×3.08, OCI ×5.25였다 | E1·E2 |
| 9 | 조건당 최소 2회. **조건 안 편차 < 조건 사이 차이**일 때만 유효하고, 반복 없이는 "차이 없음"도 말할 수 없다 | E4·E5 |
| 10 | 세션 비교 전 두 숫자가 **같은 정의**인지 본다(평균 vs 최대). 순서: 정의 → 수집 창 → 그래도 남으면 새 부하 | E5 14-5 |
| 11 | 측정 중 같은 호스트에 다른 부하(CI)를 올리지 않는다. `./gradlew --stop`, 잔여 JVM 정리, `load < 1.5` | E4 59.66ms 회차 |

절차는 가설(틀렸다고 볼 결과 포함) → 판정·압박 지표 선택 → 스모크 → 한계선 → 조건 비교(조건당 2회·동일 초기 상태·A→B→A·조건 적용 확인) → 판정이다.
당시 남은 한계: `dropped_iterations` 임계 캘리브레이션 미완, 측정 도구 해상도(k6 폴링 0.5초가 종단 지연 바닥 517~522ms를 만듦), 부하 시간·워밍업 기준 미정, 배경 부하와 팬아웃의 겹침 시점이 결과를 흔듦.

---

<a id="relay-laptop"></a>

## E1. Outbox 릴레이 처리량 개선 (2026-08, 노트북)

**질문** — 9개 서비스가 공유하는 Outbox 릴레이는 얼마나 빠르고, 어디가 병목인가. `relay()`가 배치 전체를 `send().get()`으로 순차 대기했다.

**조건**
- 호스트 macOS 8GB RAM, Docker 4GB. MySQL 8.0·Kafka 3.9·Redis 7 컨테이너, catalog(8081)·order(8082)는 호스트 `bootRun`. Elasticsearch·MongoDB·Grafana는 메모리 부족으로 제외.
- HTTP 부하는 주문 생성 경로가 먼저 포화(목표 400 RPS → 실제 74 RPS, `dropped_iterations` 15,795, p95 5.08s, 실패 3.34%)해 쓸 수 없었다. 그래서 **DB에 20,000건을 직접 적재하고 배수 속도**를 쟀다(`scripts/perf/relay-drain.sh`).
- 세 단계 모두 같은 스크립트·같은 20,000건·같은 키 분포(전부 다른 키). 단계별 반복 횟수는 원문에 기재가 없다.

**결과**

| 단계 | 처리량 | 직전 대비 | 기준선 대비 | 비고 |
|---|---:|---:|---:|---|
| 기준선 | 138.0 events/s | — | — | 144.9초, 릴레이 1회 p50 0.243s·p95 0.763s (307회, 배치 최대 200) |
| + 키 단위 웨이브 발행 | 156.1 events/s | **×1.13** (+13%) | ×1.13 | 배치 처리 0.47s → 0.28s |
| + 연속 배수(배치가 가득 차면 대기 없이 다음 배치) | **480.5 events/s** | **×3.08** | **×3.48** | 소요 128.1초 → 41.6초 |

기준선은 `주기 = 고정 대기 1.00s + 배치 처리 0.47s = 1.47s`, `200 / 1.47 = 136 events/s`(측정 138)로 설명됐다. 주기의 68%가 유휴였고, 웨이브 발행 뒤에는 고정 1초 대기의 비중이 78%로 올라갔다.

**해석·한계**
- 웨이브 발행은 [D-013](defects.md#d-013) 순서 수정과 같은 변경이다. 같은 `partitionKey`는 순서대로, 다른 키는 동시에 보내 대기 횟수가 배치 크기에서 최장 체인 길이로 줄었다. 앞 이벤트가 실패하면 같은 키의 뒤 이벤트는 그 회차에서 보류된다.
- 연속 배수는 배치마다 트랜잭션을 따로 열고 `max-batches-per-cycle`(기본 10)로 한 회차의 독점을 막는다. 여러 배치를 한 트랜잭션으로 묶으면 `FOR UPDATE SKIP LOCKED` 락 보유가 길어진다.
- "138 → 480"은 두 수정을 합친 값이다. 기여는 웨이브 ×1.13, 연속 배수 ×3.08로 나눠 인용한다.
- 원문: [performance.md 1~6장](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/performance.md)

<a id="relay-oci"></a>

## E2. 같은 개선의 OCI 재측정과 비용 모델 (2026-08)

**질문** — E1의 개선폭이 다른 호스트에서도 같은가. 연속 배수의 적정 상한은 얼마인가.

**조건** — OCI Ampere A1 4코어·23GB, aarch64 Ubuntu 20.04, 당시 컨테이너 19개(현재 전체 스택 구성 수가 아니다). 웨이브 발행은 적용된 상태에서 `max-batches-per-cycle`만 1·3·10으로 바꿨다. `mbpc=1`이 개선 전(연속 배수 없음) 동작과 같다. 즉 이 비교는 **배치 연속 처리 하나의 효과**다.

**결과**

| `max-batches-per-cycle` | 1 | 3 | 10 |
|---|---:|---:|---:|
| 처리량 (events/s) | **180.7** | 451.0 | **948.7** |

- 같은 개선이 OCI에서 **×5.25**(노트북 E1은 ×3.08). 노트북에서 0.28초였던 같은 배치가 OCI에서는 **0.021초**였다 — 0.28초는 브로커(`acks: all` 단일 브로커)가 아니라 노트북의 비용이었다.
- 튜닝 실험의 근사 비용은 `배치당 20ms + 이벤트당 0.48ms`. 폴링을 충분히 줄였을 때의 계산상 상한은 약 2,080 events/s, 관측 최고 약 1,315는 그 63%다.
- 타이머가 관측한 발행 구간은 전체 배치 시간의 12~30%였고 나머지 큰 비용은 커밋 구간이었다. JDBC 배치 50 → 200은 바인딩까지 확인했지만 효과가 없었다.
- 회차당 배치 수 1 → 10과 폴링 200ms(E3)는 적용했고, concurrency 3·배치 크기 400은 후보로 남겼다.

**해석·한계** — 개선폭은 호스트에 따라 달라진다. 느린 기계에서 잰 개선폭은 과소평가였다. 호스트의 다른 워크로드는 실험 전 확인했지만 연속 감시하지는 않았다.
원문: [performance.md 요약·8-3·8-4](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/performance.md), [튜닝 실험 당시 기록](https://github.com/tlswltjq/esd-platform/blob/1a182b8/docs/perf-tuning.md)

<a id="poll-interval"></a>

## E3. 폴링 간격 1000 → 200ms (2026-08-13)

**질문** — 고정 폴링 대기를 줄이면 종단 지연이 얼마나 줄고 무엇을 내는가.

**결과** — `poll-interval-ms` 1000 → 200 적용(`7574ea2`). 종단 p95 **1.30s → 0.56s**, 대가는 MySQL CPU **약 +1.5%p**. 폴링 변경 후 종단 p95의 회차 간 편차도 46% → 0.4%로 줄었다.

**해석·한계**
- 과거 트레이스 예시의 소비 시작 `+527ms`, 후속 전달 `+759ms`에는 DB 처리 시간만이 아니라 릴레이 폴링 대기가 들어 있었다. 상수로 줄일 수 있는 것은 여기까지이고, 더 내리려면 적응형 폴링이 다음 수순이었다.
- 종단 지연을 0.5초 간격으로 조회한 실험의 중앙값 약 528ms에는 관측 해상도의 한계가 있다(`min` 517~522ms 반복).
- 현재 스택을 새로 측정한 값이 아니다. 원문: [performance.md 요약](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/performance.md)

<a id="http-relay"></a>

## E4. HTTP 쓰기 경로와 릴레이 ON/OFF (2026-08)

**질문** — 릴레이 개선이 API에 영향을 주는가. 릴레이는 쓰기 경로 지연에 얼마를 얹는가.

**첫 비교는 무효였다(노트북, 7장).** 개선 후 악화로 보였지만 **릴레이를 꺼도 같은 숫자**였다.

| 구성 | RPS | p95 | 실패율 |
|---|---:|---:|---:|
| 기준선 (개선 전) | 74.1 | 5.08s | 3.34% |
| 개선 후 `max-batches=10` | 44.8 | 10.0s | 36.1% |
| 개선 후 `max-batches=1` | 46.5 | 8.68s | 31.4% |
| 릴레이 완전 비활성 | 44.9 | 9.9s | 38.5% |

원인 정황은 호스트 메모리 압박(`pageouts` 150만, 여유 32%), 첫 기준선만 부팅 직후, 실패 전부 HikariCP 고갈(`total=20, active=20, idle=0, waiting=161`)이다. 세 구성 모두 포화였다.

**재측정(OCI, 9장)** — OCI Ampere A1 4코어 23GB, 인프라 9 + 앱 10 전부 컨테이너, swap 0~1 MiB, k6도 컨테이너. 비교는 `order-soak.js` 60 RPS 고정(한계선의 약 45%), 회차마다 `orders`·`outbox_event`를 비우고 order 재기동, 조건당 2회.

| 계단식 20→400 RPS | RPS | p95 | 실패율 | 최대 VU |
|---|---:|---:|---:|---:|
| 릴레이 ON | 132.5 | 466.42ms | 0.00% | 252 |
| 릴레이 OFF | 133.2 | 84.09ms | 0.00% | 63 |

| 60 RPS 고정 | 회차 | RPS | avg | p95 | 실패 | pending |
|---|---|---:|---:|---:|---:|---:|
| ON | r1 | 60.00 | 21.23ms | **42.60ms** | 0.00% | 0 |
| ON | r2 | 59.98 | 25.28ms | **43.12ms** | 0.00% | 0 |
| OFF | r1 | 59.98 | 18.99ms | **22.37ms** | 0.00% | 5,398 |
| OFF | r2 | 59.97 | 19.08ms | **24.10ms** | 0.00% | 5,398 |

**해석·한계**
- 릴레이는 쓰기 경로 p95에 **약 19ms(1.85배)**를 얹고 처리량은 줄이지 않는다. 조건 안 편차 0.5ms / 1.7ms, 조건 사이 19ms라 유효하다. OFF의 `pending` 5,398 = 생성 주문 수가 대조군 검증이다.
- 비교 중 같은 호스트에서 CI가 돌아 p95 59.66ms로 튄 회차(정상 42.60 / 43.12ms)는 버리고 다시 쟀다.
- 릴레이 **유무** 비교이지 개선 전후 비교가 아니다. "같은 커넥션 풀" 가설은 E5 13-5에서 기각됐고, 원인 하나(갭 락)는 E6에서 쟀다. 이 19ms는 `poll-interval-ms: 1000` 시절 값이다.
- 원문: [performance.md 7~10장](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/performance.md)

<a id="consumer"></a>

## E5. 받는 쪽: 랙 관측과 `listener.concurrency` 1 ↔ 3 (2026-08)

**질문** — 받는 쪽이 보내는 쪽을 따라오는가. 리스너 동시성을 파티션 수(3)로 올리면 무엇을 얻고 무엇을 내는가.

**랙 지표부터 틀렸다.** `kafka_consumer_fetch_manager_records_lag`는 직전 fetch에서 본 값이라 컨슈머가 멈추면 같이 멈춘다. 실제 랙 113,517건 동안 0을 보고했다([D-026](defects.md#d-026)). 이후 판정은 브로커 오프셋(`tools/observability/collect-lag.sh`, `kafka-exporter`)으로 옮겼다.

**조건 공통** — 60 RPS 고정(한계선 약 절반), 회차마다 DB 정리·컨슈머 오프셋 `--to-latest`·대상 앱 재생성, A→B→A 대조군. 12~14장은 Intel i5-8600 6코어 32GB / OrbStack(15.7~16.8GB) 전체 컨테이너.

| 측정 | 결과 |
|---|---|
| payment 한계 (OCI, 2026-08-10) | `concurrency=1` **141.1 events/s** = 릴레이 948.7의 6.7분의 1. `concurrency=3`이면 364.1 events/s |
| 한계선 (12장, 계단식) | 121.7 req/s, p95 1,608.7ms, 실패 0.00%. 릴레이 32,862건·최대 1,574 events/s, `stove_outbox_pending` 최대 271 → 최종 0, **브로커 랙(payment) 최대 27,845 → 최종 27,474**. payment는 초당 31건 소화(50배 차이) |
| 한계선 재현 (14장) | 120.91 RPS, 브로커 랙 최종 27,427, HTTP 실패 0%, outbox 0. 포화 구간에서만 order 풀 `pending` 179 |
| 12장 c=1→3→1 (60초) | 랙 최종 2,285·2,119 / 325·210 / 재확인 2,283. 소비 평균 32.1 → 77.5 events/s (**×2.41**, OCI ×2.55). API p95 평균 207 → 367ms(×1.77) |
| 13장 포화 위 c=1→3→1 (배경 9,000건·150초) | 지급 성공률 **50% → 100%**, 랙 최종 5,756 / 159·546 / 재확인 5,741, 배수 19.0 / 52.6·51.7 / 19.2 per s. 풀 `pending` 5회차 전부 0, `active` 최대 5/20. API p95 c=1 160.7~180.8 안에 c=3 165.5·167.7 |
| 14장 독립 재현 c=1→3→3→1 | 성공률 10% / 100% / 100% / 20%, 랙 최종 4,899 / 0 / 0 / 4,844, 정상 소비 19.0 / 55.0 / 53.7 / 19.0 per s, 풀 `pending` 전부 0. API p95 c=3 158.5·156.9가 c=1 범위 147.4~161.0 안 |

**해석·한계**
- 생산자 지표(실패 0%, `pending` 0)가 전부 초록인 회차에 브로커 랙 2,285건이 남아 있었다. 예전 도구로는 그 회차가 통째로 초록이었다.
- concurrency 3은 소비율 2.41~2.55배, 성공률 10~50% → 100%, 잔여 랙 5,741~5,756 → 159~546을 줬다. 12장의 "API p95 ×1.77" 대가는 표본 2.5배·150초 측정(13·14장)에서 **재현되지 않았다**(재기동 직후 워밍업 가능성). 리스너 처리시간 증가(50.9 → 61.2ms)는 두 측정 모두에서 관측됐다.
- 커넥션 풀 병목 가설은 **60 RPS + 5 VU에서 기각**됐다. 풀 20개가 부족해지는 부하는 재지 않았다.
- c=1 성공률은 겹침 시점에 좌우된다(거의 동시 출발 50%, 배경 부하 25초 뒤 얹으면 10~20%). 조건 없이 인용하지 않는다.
- 13·14장 배수 속도 1.7배 차이는 평균(19.0·52.6)과 최대(33.0·75.3)를 비교한 착오였다. 같은 정의로 읽으면 두 세션이 2% 안에서 일치한다.
- 오염 회차 둘은 버렸다: 시작 랙 5,686(리셋 직후 그룹 멤버 미이탈 경합)과 21,971(bash 내장 변수 `GROUPS`로 오프셋 리셋이 다른 그룹에 `rc=0`으로 성공).
- 결정: `concurrency`는 기본값 1을 유지했다(파티션 3개는 확장 여지). 랙이 0인 평상시에는 변화가 없고, 밀리는 구간에서 올릴 신호는 랙(`ConsumerLagGrowing`)이다.
- 원문: [performance.md 11~14장](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/performance.md)

<a id="isolation-ab"></a>

## E6. 격리 수준과 주문 쓰기 지연 A/B (2026-09-14)

**질문** — 릴레이의 `FOR UPDATE SKIP LOCKED`가 REPEATABLE READ에서 `idx_outbox_pending`에 넥스트키 락을 잡고 Kafka ack를 기다리는 동안, 주문의 outbox INSERT가 기다리는가([아키텍처 R1](architecture.md#r1)).

**조건** — 기준 코드 `1a182b8`, OCI Ampere A1 4코어·23GB. order 커넥션의 기본 격리 수준만 READ COMMITTED로 바꿨다(Hikari `transactionIsolation`, 코드 변경 없음). 60 RPS 주문 생성 90초씩 **RR → RC → RC → RR**(`scripts/perf/run-isolation-ab.sh`). CI 러너 정지. 공용 스택 데이터를 지우지 않으려고 테이블을 비우지 않았고, A-B-B-A 순서와 회차별 초기 행 수로 누적 효과를 대조했다.

| 회차 | order 격리 수준 | p95 | p90 | 평균 | 90초간 InnoDB 행 락 대기 |
|---|---|---:|---:|---:|---|
| rr-1 | REPEATABLE READ ×20 | 26.42ms | 21.41 | 15.67 | **404회**, 누적 3,806ms (건당 9.4ms) |
| rc-1 | READ COMMITTED ×20 | 21.26ms | 18.53 | 14.75 | **0회** |
| rc-2 | READ COMMITTED ×20 | 21.82ms | 18.78 | 14.99 | **0회** |
| rr-2 | REPEATABLE READ ×20 | 26.04ms | 21.01 | 15.48 | **400회**, 누적 3,571ms (건당 8.9ms) |

**해석·한계**
- 네 회차 모두 5,400건·누락 0·실패 0. 조건 안 p95 편차(0.38·0.56ms)가 조건 사이 차이(약 4.7ms)보다 작다. 요약하면 행 락 대기 회차당 400회 → 0회, 쓰기 p95 26.2 → 21.5ms.
- 바꾼 것은 격리 수준 하나다. order에서 범위를 잠그는 문장은 릴레이 조회뿐이므로 400회는 넥스트키 락을 기다린 outbox INSERT다([DB 락 실험 1](../tools/db-lab/README.md)의 메커니즘). 락 대기는 주문 수의 약 7.4%, 평균 9ms, p95 약 4.7ms(×1.22).
- E4의 +19ms(`poll-interval-ms: 1000` 시절)와 크기를 맞대지 않는다. 그 설정에서 락 경합의 몫은 **[추가 확인 필요]**. 브로커 장애 중 실패 전파는 재현하지 않았다.
- 원문: [performance.md 15장](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/performance.md), 도구 [run-isolation-ab.sh](https://github.com/tlswltjq/esd-platform/blob/e32750ffc95dee1fe5b59b2e248859f84aa77154/scripts/perf/run-isolation-ab.sh)

<a id="kafka-auto-instrumentation"></a>

## E7. Kafka 자동 계측만 켜면 트레이스가 틀리는가 (2026-08-21)

**질문** — Outbox 릴레이가 `traceparent`를 직접 복원하는 대신 Spring Kafka 자동 계측(`spring.kafka.template.observation-enabled`)에 맡기면 어떻게 되는가. 이 판단은 켜 보지 않고 적은 것이었다.

**조건** — OCI Ampere A1 전체 스택. payment만 `poll-interval-ms=10000`으로 두어 승인 콜백 3건이 반드시 한 배치에 들어가게 했다. `observation-enabled`만 바꿔 off 2회·on 2회, 네 회차 모두 릴레이가 `outbox relay 처리 3건`을 찍어 배치 조건이 같았음을 확인했다. 판정은 license 지급 로그의 `[license,traceId,spanId]`. 측정 중 CI 러너를 멈췄다.

| 조건 | 회차 | 릴레이 배치의 traceId | 주문 3건의 컨슈머 traceId |
|---|---|---|---|
| off (현재 동작) | 1 | `1c821b29…` | `ad737b86…` · `03a96e64…` · `b6fd9329…` — 셋 다 다르고 릴레이와도 무관 |
| off | 2 | `5912f31a…` | `030b4996…` · `ee1833df…` · `89d89440…` — 셋 다 다름 |
| on | 1 | `0fbf7905…` | 셋 다 `0fbf7905…` — 릴레이 배치와 동일 |
| on | 2 | `25209d79…` | 셋 다 `25209d79…` — 릴레이 배치와 동일 |

**해석** — ① 자동 계측이 릴레이가 복원한 `traceparent`를 덮어쓴다 ② 컨슈머 트레이스가 원 요청이 아니라 릴레이 폴링 회차에 붙는다 ③ 한 배치의 무관한 주문 셋이 같은 traceId를 공유한다. 원복까지 마쳤다(컨테이너 21개 복귀). 이 판단과 대안은 [결정 17](decisions.md#17-추적-컨텍스트를-이벤트와-함께-저장한다)에 있다.

<a id="chaos"></a>

## E8. 부하 중 장애 주입 (2026-08-15~16)

**질문** — Saga 보상·컨슈머 재시도·멱등 가드·DLT는 평상시 아무 일도 하지 않아 부하 테스트로는 실행되지 않는다. 장애 중에 돈과 물건의 짝이 맞는가.

**조건 공통** — Intel i5-8600 6코어 32GB / OrbStack, 인프라 10 + 앱 10 전부 컨테이너, 배포 게이트 14건 통과 상태에서 시작. 결말은 API 폴링이 아니라 DB에서 직접 센다: `fulfilled`(PAID·라이선스 있음), `parked`(PAID·없음, DLT에 있어야 함), `refunded`(CANCELED·없음), `inconsistent`(CANCELED·있음).
장애는 license에만 닿도록 MySQL 권한으로 넣었다(공유 MySQL 컨테이너를 끄면 결제를 흘릴 수 없다). `license-db-denied`는 `stove_license` 스키마 전체, `license-table-denied`는 `license` 원장 테이블만(outbox·inbox 정상), `license-stopped`는 프로세스 정지다. `fault.sh`가 주입 직후 프로브로 실제 차단을 확인한다 — 첫 회차에서 `REVOKE`만으로는 HikariCP가 붙든 커넥션 20개 때문에 아무것도 끊기지 않아 `KILL`이 필요했다.

<a id="chaos-refund"></a>

### 시나리오 1c — 장애 중 정상 결제가 환불되는가 ([D-027](defects.md#d-027)·[D-028](defects.md#d-028))

조건: 주문 40건 @ 2/s, 부하 시작 +5초에 주입, 60초 유지, 복구 후 90초 드레인. 조건당 1회.

| | 대조군(장애 없음) | `license-db-denied` 수정 전 | 수정 후 | `license-table-denied` 수정 전 | 수정 후 |
|---|---:|---:|---:|---:|---:|
| fulfilled | 40 | 39 | 37 | 32 | 33 |
| parked (DLT) | 0 | 1 | 3 | 0 | **7** |
| **refunded** | 0 | 0 | 0 | **8** | **0** |

- 수정 전 스키마 차단에서는 보상 기록(`outbox_event` 쓰기)도 같이 실패해 우연히 안전했고, 테이블 차단에서는 보상이 적재돼 **8건이 환불**됐다. 스키마 차단 회차의 DLT 2건 중 1건은 이미 지급이 끝난 주문이었다(지급 커밋 후 오프셋 커밋 전 재배달 → 재처리 실패 → 보상 시작).
- 수정: 자동 환불 조건을 "실패했고, 저장소 탓(`DataAccessException`·`TransactionException`·`SQLException`, 원인 사슬 끝까지)이 아니며, 실제로 지급되지도 않았다"로 좁혔다. 실측 예외는 `CannotCreateTransactionException`이었고 `DataAccessException`이 아니었다.
- 보류 7건을 `POST /api/v1/ops/dlt/replay?topic=stove.payment.v1.DLT&max=50`(`{"replayed":9}`)로 재투입하자 **1초 안에 7건 전부 지급**, 대사 결제완료 115 : 라이선스 115. 수정 전 회차의 `CANCELED 8`은 되돌아오지 않는다.
- 환불(보류) 건수는 결제량이 아니라 재시도 회전 수에 비례한다. 지속시간을 바꿔 잰 회전 주기(수정 후 보류 건수로 계수 측정):

| 장애 종류 | 장애 시간 → 보류 건수 (초/건) | 계수 |
|---|---|---:|
| `license-table-denied` | 30초 → 4 (7.5), 60초 → 7 (8.6), 120초 → 16 (7.5), 240초 → 31 (7.7) | 평균 **7.8초** |
| `license-db-denied` | 60초 → 3 (20.0), 1020초 → 52 (19.6) | **19.8초** |

  처음 적은 "7초"(백오프 1+2+4만 센 값)는 틀렸다. 차이는 `connection-timeout` 3초 × 4회 시도에서 나온다. 10분 장애의 환불 건수 추정은 77건 / 30건이었다.

<a id="chaos-replay"></a>

### 시나리오 1b — 유실된 원장을 카프카 재처리로 되살릴 수 있는가 ([D-030](defects.md#d-030))

깨끗한 스택에 200건을 넣고 `license` 원장만 지운 뒤 오프셋을 되돌렸다. 두 회차의 차이는 절차의 한 줄(가드 행 삭제)뿐이다.

| | 가드 행 삭제 없이 | 가드 행 삭제 포함 |
|---|---:|---:|
| 복구된 주문 | **0** | **200** |
| 대사(결제완료 : 라이선스) | 200 : 0 | 200 : 200 |
| 복구 속도 | — | 16.7 건/s |
| 컨슈머 ERROR 로그 | **0** | 0 |

0건 복구가 성공과 구분되지 않았다. 운영 재처리 수단 셋(오프셋 리셋·DLT 재투입·Outbox 재적재)은 모두 `event_id`를 보존한다. 산출물은 코드가 아니라 [runbooks/license-db-loss.md](runbooks/license-db-loss.md) 절차다.

### 시나리오 2b·2c·1a — 가격 창·캐시·다운로드 격리

| 시나리오 | 결과 |
|---|---|
| 2b 만료된 가격으로 결제되는가 ([D-029](defects.md#d-029)) | 39,000원 주문 → 상품 78,000원으로 변경 → 주문 나이 30일로 되돌림 → 결제 승인 → PAID 39,000원·라이선스 지급. 창의 크기가 무한이었다. 수정(사전등록 창 `stove.payment.window` 기본 30분) 후 `PAYMENT_WINDOW_EXPIRED`, 만료 주문의 PG 거래 0건, 30분 이내 주문은 변화 없음 |
| 2c Redis 캐시가 만료된 가격을 먹이는가 | **기각.** 캐시를 실제로 데운 뒤 DB만 78,000으로 바꾸자 `GET /products/1`은 39,000(캐시), `POST /products/quote`는 78,000. 금액 확정 경로는 캐시를 타지 않는다. 반대 방향(`PRICE_MISMATCH`로 못 사는 창, 정상 경로는 TTL 5분 상한)은 금전 손실이 없어 결함으로 올리지 않았다 |
| 1a license가 죽어도 다운로드가 되는가 | `license-stopped`(프로브 000) 중 다운로드 티켓 **20/20 성공**, 평균 9.3ms, 매니페스트 200. 대조로 license 라이브러리는 000 |

<a id="chaos-alerts"></a>

### 알람은 실제로 울리는가 (2026-08-15~16)

조건: 부하 2/s, 장애 15분, `tools/observability/watch-alerts.sh`가 10초마다 알람·랙·커밋 오프셋을 한 줄로 기록. 2회차는 `run-scenario.sh --repeat --control`로 대조군을 회차마다 바로 앞에 붙였다.

| | 회차 A `license-stopped` | 회차 B `license-db-denied` |
|---|---|---|
| 커밋 오프셋 | 얼어붙는다 (208 고정) | 움직인다 (800 → 855) |
| `ConsumerStalled` | +297s 발화 (2회차 311s) | 끝까지 안 울림 |
| `MessagesDeadLettered` | 안 울림 (DLT가 안 생긴다) | +52s 발화 (2회차 39s) |
| 결말 1회차 / 2회차 | 600/600 정상 / 600/600 정상 | 748 정상·52 보류·환불 0 / 753 정상·47 보류·환불 0 |
| 대조군(2회차) | 600/600 정상 | 800/800 정상 |

| 장애 → 알람 | 1회차 | 2회차 |
|---|---:|---:|
| DLT 첫 건 → `MessagesDeadLettered`(critical) | 52초 | 39초 |
| 컨슈머 정지 → `ConsumerStalled`(critical) | 297초 | 311초 |
| 랙 500 돌파 → `ConsumerLagGrowing`(warning, 수정 후) | 598초 (장애 후 +884s 발화) | 장애 후 +855s(A) · +865s(B) 발화 |
| 컨테이너 정지 → `ServiceDown`(critical) | — | 140초 (pending 19초) |

- 두 알람은 서로 다른 장애를 잡고, 어느 하나도 둘 다 잡지 못한다. 편차는 스크레이프 격자(10초) 한두 칸(+14s·−13s)이다.
- 수정 전 `ConsumerLagGrowing`(`lag_sum > 500` + `for: 10m`)은 랙 592가 10분 넘게 고정인데 한 번도 울리지 않았다. 랙 표본 63개 중 3개 결측이 `for` 시계를 4회 리셋했고, 결측 5.3%로 60표본 연속 확률은 `0.947^60 ≈ 4%`다([D-031](defects.md#d-031)). `min_over_time(...[10m]) > 500`으로 바꾼 뒤 돌파 후 정확히 10분(+884s)에 발화했다. 결측 원인은 익스포터 플래그였다([D-032](defects.md#d-032)).
- `ConsumerLagMetricGaps` 임계 0.75는 license 그룹 하나(0.95~0.97)만 보고 정해 즉시 발화했다. 10분 창 보존율은 그룹마다 0.750~0.983이었고 임계를 0.5로 낮췄다.
- "보류는 되돌릴 수 있다"의 실제 크기는 **알람 1분 + 재투입 1초**였다.
- 부하·장애 시간 근거: 드레인 90초(최악 회전 19.8초의 4회전 이상)와 장애 15분(가장 느린 알람, 여유 16~45초)은 근거가 있다. 장애 60초는 사후에 근거가 생겼고, 부하 2/s와 주문 건수(40·600·800)는 근거가 없다. 판정 방향(환불 8 → 0)은 1회로 섰지만 시나리오 1c 자체는 조건당 1회다.
- 원문: [chaos.md](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/chaos.md)

<a id="resilience"></a>

## E9. 중단·복구 시나리오 R-01~R-08 (2026-08-17)

**질문** — E8의 판정은 사람이 스크립트를 돌려야 나온다. "서버가 중단됐을 때 보장되는 것"을 CI가 지키는 테스트로 고정할 수 있는가.

| ID | 시나리오 | 보장 | 층·테스트 |
|---|---|---|---|
| R-01a | 배포로 앱이 내려간다 — 설정 | 열 앱 graceful, 컨테이너 유예 > 스프링 종료 단계 | 단위 `DeploymentShutdownContractTest` |
| R-01b | 같은 상황 — 동작 | 진행 중 요청이 실제로 완주 | 단위 `GatewayGracefulShutdownTest` |
| R-02 | 발행 커밋 직후 릴레이 중단·재기동 | 적재를 목격하지 않은 인스턴스가 폴링으로 회수, DEAD를 되살리지 않고 백오프를 건너뛰지 않음 | 통합 `RelayRestartRecoveryTest` |
| R-03 | license 중단 중 결제 완료 | 재기동 후 따라잡고 이중 지급하지 않음 | 통합 `ConsumerRestartCatchUpTest` |
| R-04 | 취소 도중 payment 중단 | 스케줄러가 스스로 확정까지 | 통합 `RefundSweeperWiringTest` |
| R-05 | 구 Order 만료 | 2026-10-16 MVP에서 만료 스케줄러 제거 — 현재는 결과 없이 PENDING 유지 | 범위 변경 ([Order 안내 원문](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/order-guide.md)) |
| R-06 | license 컨테이너 실제 정지 | 장애가 번지지 않고 복구 | e2e `ServiceOutageChaosTest` (`:e2e:chaosTest`) |
| R-07 | 저장소 장애로 지급 보류 | 재투입하면 지급까지 끝남 | 통합 `DeadLetterReplayRecoveryTest` |
| R-08 | 스윕 인스턴스 여러 대 | 본문이 한 번만 돈다 | 통합 `RefundSweeperSingleExecutionTest` |

**조건·결과** — OCI 4코어 aarch64 / 24GB(로컬 Docker 3.83GB로는 전체 스택 20종 불가). `./gradlew build` **단위 945·통합 230·실패 0**(신규 18건, 5분 37초), `:e2e:e2eTest` 46/46(22초, `chaos` 태그 제외), `:e2e:chaosTest` 5/5(16초), `scripts/stack-wait.sh` 14/14(회차 뒤 원상복구).

**해석·한계**
- 시나리오를 붙이자 [D-034](defects.md#d-034)(gateway만 graceful 없음)·[D-035](defects.md#d-035)(컨테이너 유예 10초 < 스프링 30초)·[D-036](defects.md#d-036)(통합 컨텍스트 증가로 `Too many connections`)이 나왔다. 수정 후 `StopTimeout: 40` 반영을 `docker inspect`로 확인했다.
- R-01b는 처음에 핸들러 2초라 리액터 네티 `disposeNow` 기본 유예 3초 안에 끝나 `immediate`에서도 통과했다. 8초로 올려 차이를 만들었다.
- 하네스 자신의 오류 셋: R-03의 `anyMatch(isRunning)`이 빈 목록에서 거짓 통과, R-07의 `@MockitoSpyBean`이 컨텍스트를 한 벌 더 만들어 같은 그룹에 리스너가 붙음(→ 원장 테이블 RENAME으로 대체), R-08의 `delete from shedlock`이 이후 획득을 조용히 실패시킴(→ 만료로 대체).
- 남은 것: R-06은 CI에 없다. R-01b는 WebFlux 게이트웨이 하나만 본다. 커밋 실패로 생기는 중복 발행 창, 락을 쥔 채 죽었을 때의 최대 5분(`lockAtMostFor = "PT5M"`) 공백은 재지 않았다.
- 원문: [resilience-scenarios.md](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/resilience-scenarios.md)

<a id="tempo"></a>

## E10. Tempo 분산 추적 도입과 Payment 추적 복원 (2026-10-24)

**질문** — 기존 Tempo·Grafana로 HTTP 추적이 실제로 이어지는가. 내구 접수 뒤 다른 스레드·재시작 후 처리되는 Payment에서 원래 요청 trace가 유지되는가([#99](https://github.com/tlswltjq/esd-platform/issues/99)). 수집기 장애·샘플링 0에서도 업무가 끝나는가.

**조건** — 기준 revision `d7fc8d4`, 로컬 OrbStack 격리 Compose(실행별 프로젝트·포트·DB·Kafka·MinIO·Tempo 볼륨), Tempo `2.9.4`, Grafana `12.2.1`, 같은 Jib 앱 이미지, `TRACING_SAMPLE_RATE=1`. 실행 순서는 사용자가 확정한 **공통 기반 검증 → Payment 수정**이다. 시나리오 T01~T14(서로 다른 trace A·B 혼합 금지, 접수 scope 종료 후 별도 스레드, 재전달 시 최초 컨텍스트 유지, 롤백, 헤더 없음·이상 헤더, 프로세스 재시작, PG 응답 유실·재시도, 결과·Outbox 롤백, Kafka 발행 실패, scope·MDC 누출, HTTP 전파, 샘플링 0, Tempo 중단, 재실행). 초기 제한은 인프라 240초·앱 180초·Tempo 조회 90초.

| 단계 | 결과 |
|---|---|
| 수정 전 재현 | 실제 tracer·listener·별도 처리 스레드의 `twoReceiptsKeepTheirOriginalTracesAcrossThreadAndBatchBoundary` 1건이 결과 Outbox의 null 부모로 실패 |
| Payment 단위·통합 | 단위 74건·통합 34건, 실패·오류·건너뜀 0 |
| scope·MDC 보강 | 추적 통합 10건 + 실제 스케줄러 1건(11건), 실패 0 |
| 공통 기반 (`--foundation-only`) | V12 Payment 이미지로 8단계·구매 5건 통과. PG·결제·Payment Outbox·Order Inbox·보유권 각 5건 일치. Tempo 중단·복구, 샘플링 0/1, Grafana 조회, 12개 앱 정상 종료 |
| Payment 프로세스·Tempo | V13 이미지로 16단계 실패 0. 재시작·PG 응답 유실·결과 롤백·Kafka 일시 정지 중 발행 실패·복구·Tempo 중단·추적 비활성·샘플링 0/1 통과. 구매 9건, PG 거래·결제·결과 Outbox·Order Inbox·보유권·추적 메타데이터 각 9건 |
| 기존 업무 회귀 (`verify-jib.py`) | 구매·ZIP 다운로드·배분·소유권 격리·PG 지급 명세 수령·중복 없는 재시도 3단계 통과 |

**해석·한계** — 최초 부모를 `payment_request_trace`에 요청·Inbox와 함께 저장하고 처리 시도마다 그 부모의 자식 span을 만든다([결정 28](decisions.md#28-내구-접수의-추적-부모를-저장하고-처리-시도마다-복원한다)). 부모가 없는 기존 저장분은 독립 root이며 소급 복원하지 않는다. 수집기 중단·추적 비활성 구간의 trace 완전성은 합격 조건이 아니고, 복구 뒤 새 요청 수집을 확인했다. 샘플링 0은 sampled=false 입력이며 원래 trace 조회 404도 확인했다. 도중 실패 회차(11개 JVM 동시 기동의 Auth DB handshake timeout, 브로커 종료로 Docker DNS 제거)는 순차 재기동·Kafka 일시 정지로 도구를 고치고 보존했다. 원자료는 로컬 `runs/`에 있다.
원문: [tempo-tracing-plan.md](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/tempo-tracing-plan.md)

<a id="jib-oci"></a>

## E11. Dockerfile과 Jib의 OCI 비교 (2026-10-19)

**질문** — 기존 `bootJar` → Dockerfile → 레지스트리 게시를 Jib 3.5.4(exploded) 직접 게시로 바꾸면 빌드·이미지·실행이 어떻게 달라지는가.

**조건** — 기준 `2ccad87`의 수정 없는 스냅샷, 실행 모듈 11개 + `simulators/mock-pg`(12개 이미지). OCI Ampere A1 ARM64 4코어·약 24GB, Docker 28.1.1. 두 방식 같은 기반 이미지 digest(Temurin 21.0.12.1+1), UID/GID `100:101`, `JAVA_OPTS`·시간대·종료 유예·healthcheck 유지. 루프백 레지스트리(인터넷 업로드 성능 아님). 빌드는 조건별 3회, 실행은 기준 A1 → Jib B1 → 기준 A2 → Jib B2(회차마다 빈 DB·Kafka·Redis·MinIO, 메모리 상한 512MiB, sample rate 0, 20 RPS 60초). 세션 `20261019T125630Z`.

| 빌드·게시 (중앙값, 범위) | 기존 Dockerfile | Jib | 중앙값 감소 |
|---|---:|---:|---:|
| 출력 삭제 후 12개 이미지 생성·게시 | 91.68초 (89.38~93.36) | 31.75초 (31.13~47.96) | **65.4%** |
| 변경 없는 12개 이미지 재게시 | 21.73초 (21.44~21.82) | 19.47초 (19.21~20.21) | **10.4%** |
| Store 클래스 하나 추가·변경 후 게시 | 20.56초 (19.86~22.25) | 14.41초 (14.15~14.69) | **29.9%** |
| 출력 삭제 조건 호스트 busy CPU | 195.67 CPU초 | 97.70 CPU초 | 50.1% |

| 이미지 (gzip 압축 레이어 바이트) | 기존 Dockerfile | Jib | 해석 |
|---|---:|---:|---|
| Store 이미지 레이어 합계 | 231.70MiB | 150.63MiB | 약 35.0% 감소 |
| 12개 이미지 논리적 합계 | 2,613.04MiB | 1,723.87MiB | 34.0% 감소(공통 기반 중복 포함) |
| 12개 공개본의 고유 blob 합계 | 1,842.92MiB | 532.68MiB | **71.1% 감소** |
| Store 클래스 변경 시 변경 레이어 | 161.69MiB | 17.90KiB | 의존성 재전송 감소(회선 계측값 아님) |

| 실행 (회차별 percentile의 중앙값, 두 회차 범위) | 기존 Dockerfile | Jib | 해석 |
|---|---:|---:|---|
| 12개 앱 HTTP health 준비 완료 | 110.60초 (110.53~110.67) | 94.80초 (92.12~97.48) | 이 조건에서 14.3% 단축 |
| 상품 조회 p50 / p95 | 7.40 / 9.02ms | 7.39 / 8.89ms | 범위 겹침 |
| 상품 조회 p99 | 16.49ms (16.30~16.69) | 11.21ms (10.41~12.00) | 감소 관측, 원인·재현성 미확인 |
| 60초간 앱 12개 CPU 합계 | 25.40 CPU초 | 24.69 CPU초 | 범위 겹침 |
| 평균 working set 합계 | 3,956.81MiB | 3,869.17MiB | 범위 겹침 |
| 본 측정 요청·실패 | 2,400건·0건 | 2,400건·0건 | 목표 20 RPS 충족 |

기계 판독 결과(`jib-oci-results.json`, `complete: true`)에서 옮긴 추가 중앙값: 변경 없는 재게시의 호스트 busy CPU 64.86 → 56.04 CPU초, 클래스 변경 게시 46.47 → 38.80 CPU초(소수 둘째 자리 반올림), Jib 클래스 변경 시 변경 바이트 18,329 bytes. 원본 JSON은 [고정 링크](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/jib-oci-results.json)에 있다.

**해석·한계** — 가장 분명한 효과는 이미지 생성·게시 시간과 변경 레이어·이미지 사이 중복 blob의 감소다. 기존 Store 이미지의 약 80.84MiB JAR 복사·소유권 변경 레이어 중복이 크기 차이에 작용했고, Dockerfile에도 `COPY --chown`·레이어 분리를 적용할 수 있으므로 Jib의 고유 우위로 일반화하지 않는다. clean-output Store digest는 양쪽 모두 3종류라 재현성은 주장하지 않는다. 빌드 시간 감소를 CI 시간 감소로 환산하지 않는다. 예비 회차(인증 필요 readiness 경로, 12개 JVM 동시 기동)는 집계에서 제외했다. 이후 2026-10-21부터 기본 실행은 Jib이며 Dockerfile은 0개다.
원문: [jib-oci-comparison.md](https://github.com/tlswltjq/esd-platform/blob/0cc225bf/docs/jib-oci-comparison.md), 재현 도구 [tools/image-benchmark](../tools/image-benchmark/README.md)

<a id="messaging-comparison"></a>

## E12. 메시징 기술 비교 — Kafka·RabbitMQ·Redis Streams·브로커 없음 (2026-11-17, 평시 부하)

> 이 실험은 [결정 209](decisions.md#messaging-symmetric-modules) 구조(브로커 중립 포트 + adapter 다섯, 설정으로 고름)에서 쟀다. [결정 227](decisions.md#kafka-only-messaging)로 그 구조를 지워 지금 코드로는 재현할 수 없고, 남은 시나리오(S1·S2, S3 나머지 회차)는 [결정 228](decisions.md#messaging-comparison-closure)로 재지 않는다. 아래 결과는 측정 당시의 기록이다.

**질문** — 같은 업무 코드(핸들러·Outbox·Inbox·격리)를 두고 브로커만 바꾸면 구매 여정의 완료 시간과 브로커 구간 지연이 달라지는가. 그리고 같은 보장(결정 202: 같은 키는 보낸 순서대로 한 번에 하나, 실패는 제자리 재시도 뒤 격리)을 지키려면 기술마다 무엇을 직접 만들어야 하는가. 비교 대상은 [결정 203](decisions.md#messaging-comparison-targets), 지표는 [결정 204](decisions.md#messaging-comparison-metrics)이며 이번 회차는 그중 **A 업무 완료 시간·B 브로커 구간 지연·G 대조군(HTTP)** 만 잰다.

**조건**
- 코드 `8b8260fa`(4개 adapter와 리뷰 수정이 모두 든 같은 코드, [PR #210](https://github.com/tlswltjq/esd-platform/pull/210)·[#211](https://github.com/tlswltjq/esd-platform/pull/211)·[#212](https://github.com/tlswltjq/esd-platform/pull/212)). 선택은 `stove.messaging.broker` 하나다. Store는 격리 보관 DB가 없어 모든 회차에서 Kafka로 받는다(catalog 토픽만 Kafka로도 보냄, 구매 여정 밖).
- `verify-jib.py --measure --broker <기술> --load-rate 2 --load-duration 60 --load-buyers 10`: 격리 스택(12개 앱 Jib 이미지, 회차마다 빈 DB·브로커), 열린 모델 초당 2주문 60초(예열 10초 제외, 측정 120주문), 릴레이 폴링 200ms(모든 기술 같음).
- 병렬도 3으로 맞춤: Kafka 토픽 파티션 3 = RabbitMQ (그룹, 토픽)당 키 해시 큐 3(`x-single-active-consumer`) = Redis Streams 토픽당 키 해시 스트림 3. 브로커 없음은 (그룹, 토픽)마다 한 인스턴스가 발행 모듈 `outbox_event`를 200ms마다 읽는다. Redis Streams는 게이트웨이 세션용과 따로 띄우고 AOF `everysec`.
- 순서: Kafka → 브로커 없음 → RabbitMQ → Redis Streams를 두 바퀴(조건당 2회, 섞인 순서). 측정 중 같은 호스트에서 다른 테스트를 돌리지 않았다(원칙 11). 회차마다 기존 컨테이너·볼륨 보존을 대조했다.
- 지표 A = 결제 확정(`result_occurred_at`)·주문 생성 → 보관함 구매 근거 생성(`product_license.received_at`, [결정 208](decisions.md#journey-endpoint-purchase-basis)). 지표 B = 릴레이가 보내기 직전 시각(`x-published-at`) → 소비 그룹의 `processed_event.processed_at`, 구매 여정의 5개 소비 그룹. 회차 유효성: HTTP 실패 0, 출발 지연 100ms 초과 0, 주문 실패·미완료 0, 5개 그룹 모두 120건, 음수 구간 0.

**결과** — 8회 모두 유효(120주문 완료, 실패 0). 값은 회차 1 / 회차 2.

| 지표 | Kafka | RabbitMQ | Redis Streams | 브로커 없음 |
|---|---|---|---|---|
| 결제 확정 → 구매 근거 p50 | 265 / 278ms | 259 / 251ms | 257 / 260ms | **503 / 451ms** |
| 결제 확정 → 구매 근거 p95 | 494 / 403ms | 360 / 372ms | 515 / 344ms | **726 / 634ms** |
| 주문 생성 → 구매 근거 p50 | 1053 / 1000ms | 1042 / 989ms | 1025 / 986ms | **1386 / 1288ms** |
| 주문 생성 → 구매 근거 p95 | 1573 / 1500ms | 1547 / 1526ms | 1629 / 1518ms | **1911 / 1795ms** |
| 소비 그룹별 브로커 구간 p50(5개 그룹 범위) | 25~113 / 24~104ms | 19~97 / 19~94ms | 23~116 / 17~104ms | **126~210 / 120~197ms** |
| 소비 그룹별 브로커 구간 p95(5개 그룹 범위) | 70~216 / 73~228ms | 50~207 / 49~200ms | 86~377 / 50~210ms | **239~404 / 214~341ms** |
| HTTP p95(대조군) | 96 / 95ms | 90 / 99ms | 205 / 89ms | 127 / 75ms |

**같은 보장을 누가 맡는가**(브로커 / 클라이언트 라이브러리 / 앱. 우리 구성 기준 — RabbitMQ는 classic queue, Streams·Super Streams는 비교하지 않았다. [결정 210](decisions.md#messaging-comparison-hypotheses)으로 정정)

| 항목 | Kafka | RabbitMQ | Redis Streams | 브로커 없음 |
|---|---|---|---|---|
| 같은 키 순서 | 키 → 파티션: **producer 클라이언트**의 기본 파티셔너(브로커 아님) | 키 해시 큐 N개 + 단일 활성 소비자를 앱이 구성(RabbitMQ에는 브로커 쪽 Consistent Hash Exchange 플러그인과 클라이언트 해시의 Super Streams가 있으나 쓰지 않음) | 키 해시 스트림 N개를 앱이 구성 | `(sent_at, id)` 커서 + 릴레이 단조 `sent_at`(#210 R2) |
| 같은 그룹 인스턴스 여럿일 때 한 곳만 처리 | 소비 그룹 코디네이터가 파티션을 세대(generation)로 배정 | 큐마다 단일 활성 소비자(브로커). 다만 인스턴스 사이로 큐를 나눠 주지 않는다 | consumer group은 항목을 소비자끼리 **나눠** 키 순서를 깬다 → 스트림마다 잠금 키·연장·Lua 점유 확인 읽기를 앱이 구현(#212 R1~R3) | 커서 줄 점유·펜싱을 앱이 구현(#210 R1) |
| 받는 쪽이 늦게 붙어도 지난 메시지 | 로그에 남음 | 받을 큐가 없으면 버림 → mandatory·returns로 실패 처리, 소비자 없는 토픽을 설정으로 알림(#211 R3) | 로그처럼 남음(그룹 위치 `0`) | Outbox 표에 남음 |
| 처리 실패 시 뒤 메시지 추월 방지 | Spring Kafka `DefaultErrorHandler`(클라이언트 프레임워크)가 남은 레코드를 되감음 — 브로커 기능 아님 | requeue하면 prefetch한 뒤 메시지가 앞지름 → 붙잡고 다시 처리(#211 R1) | 같은 붙잡기 공용 사용 | 커서를 넘기지 않음 |
| 발행 확인 | ack(`acks`) | publisher confirm·returns 필수, 10초 한도(#211 R2) | `XADD` id | 행 `SENT`(전달 없음) |
| (참고) 우리 구현의 교차 리뷰 high 지적 | — (포트 분리 #205의 high 2건은 배선) | 3건 | 3건 | 1건 |

마지막 행은 우리 구현 과정의 기록이다. 기술의 성질을 보여 주지 않으므로 비교 근거로 쓰지 않는다(결정 210).

**해석·한계**
- 이 부하(초당 2주문, 병렬도 3)에서는 **Kafka·RabbitMQ·Redis Streams의 완료 시간·브로커 구간 지연 차이가 회차 사이 편차 안에 있다**(예: 결제 확정 → 구매 근거 p50 251~278ms). 원칙 9에 따라 이 셋 사이에는 "이 조건에서 차이 없음"까지만 말한다. 지연으로 Kafka를 고를 근거는 없다.
- 브로커 없음은 두 회차 모두 세 기술보다 느리다(결제 확정 → 구매 근거 p50 약 1.8배, 그룹별 브로커 구간 p50 약 5배). 소비자가 200ms마다 조회하므로 전달마다 평균 약 100ms가 더해지고, 구매 여정은 여러 번 전달을 거친다.
- Redis Streams 회차 1의 HTTP p95 205ms는 회차 2(89ms)와 다른 기술 범위를 벗어난다. 대조군이 크게 바뀐 회차로 보고, 그 회차의 p95 값(515ms·377ms)은 해석에 쓰지 않는다.
- 기술 사이 차이는 수치보다 **구성에서** 나왔다. 우리가 고른 구성(RabbitMQ classic queue, Redis Streams)에서는 순서용 분할·인스턴스 사이 점유를 앱이 만들었다. Kafka에서 브로커가 맡는 것은 소비 그룹 배정·리밸런스, 로그 보존, 그룹별 offset 저장이다. 키 해시는 producer 클라이언트, 실패 시 추월 방지는 Spring Kafka 몫이다. RabbitMQ Streams·Super Streams(3.11+)는 분할·보존·단일 활성 소비자를 제공해 이 차이를 줄일 수 있으나 비교하지 않았다. Redis Streams의 잠금 기한 방식은 Redis에 기한(60초) 넘게 닿지 못하는 동안 처리 중인 핸들러가 새 점유자와 겹칠 수 있는 한계가 남는다(업무 반영은 Inbox가 한 번으로 막는다).
- 이번에 재지 않은 것: 결정 204의 **C 처리량·확장성**(포화 처리량, 소비 인스턴스 1 → 3), **D 장애 수복**(브로커 중단·재시작, 독 메시지, 느린 소비자의 RTO·RPO), **E 비용**, **F 합격 조건의 기계 검증**(아래 "같은 키 순서 위반 검사"에서 시도했으나 업무 흐름에 검사할 이웃이 없었다). 순서·점유는 기술마다 통합 테스트(실 브로커)로만 확인했다. 평시 한 부하점의 결과라 처리 용량이나 장애 시 거동으로 일반화하지 않는다.
**추가: 브로커 없음의 폴링 주기 200 → 20ms와 업무 DB 조회량**(같은 날, 같은 조건)

질문 — 브로커 없음이 느린 것은 스레드·주기 조정으로 풀리는가. 소비 스레드는 (그룹, 토픽)마다 하나이고 초당 2주문에서는 대부분 쉬므로, 늦는 원인은 처리 용량이 아니라 다음 조회까지의 대기(주기)로 본다. 주기를 줄이면 그 대가가 무엇인지 본다.

조건 — 위와 같은 스택·부하에 `--app-env STOVE_MESSAGING_DIRECT_POLLINTERVALMS=20|200`만 바꿨다. 업무 MySQL(모든 모듈 스키마가 한 서버)의 `SHOW GLOBAL STATUS` `Com_select` 차이로 초당 조회 수를 쟀다: 부하 전 10초(유휴)와 부하 드라이버 실행 구간(기동·예열 포함). `Com_select`는 **서버 전체** 카운터라 모든 앱의 백그라운드 조회(스케줄러·Outbox 릴레이 폴링 등)와 측정 조회 자체가 섞인다 — Kafka의 초당 42건이 그 공통 바탕이다. 이 6회는 유휴 창을 고정 10초로 나눴다(카운터 읽기 지연이 분모에서 빠짐). 그래서 비율은 근사치다. 이후 회차부터는 읽은 시각 사이 실제 경과 시간으로 나눈다([PR #214](https://github.com/tlswltjq/esd-platform/pull/214) 리뷰 R2). 조건당 2회, 2회차는 역순(Kafka → 200ms → 20ms). 앱 코드는 `8b8260fa`와 같고, 측정 도구에 DB 조회 수·`--app-env`를 더했다([PR #214](https://github.com/tlswltjq/esd-platform/pull/214)).

| 지표(회차 1 / 회차 2) | 브로커 없음 200ms | 브로커 없음 20ms | Kafka |
|---|---|---|---|
| 결제 확정 → 구매 근거 p50 | 475 / 463ms | 348 / 386ms | 246 / 267ms |
| 결제 확정 → 구매 근거 p95 | 727 / 664ms | 531 / 573ms | 411 / 475ms |
| 주문 생성 → 구매 근거 p50 | 1337 / 1354ms | 1160 / 1231ms | 959 / 1038ms |
| 소비 그룹별 브로커 구간 p50(범위) | 128~231 / 132~202ms | 52~126 / 48~128ms | 25~103 / 25~116ms |
| **유휴 업무 DB 초당 `SELECT`** | 254 / 254 | **1,408 / 1,352** | 42 / 42 |
| 부하 구간 업무 DB 초당 `SELECT` | 348 / 348 | 1,226 / 1,171 | 152 / 151 |
| HTTP p95(대조군) | 113 / 101ms | 110 / 121ms | 100 / 144ms |

해석 — 6회 모두 유효(120주문 완료, 실패 0, 기존 컨테이너·볼륨 보존). 이 부하(초당 2주문)에서 주기를 200 → 20ms로 줄이자 결제 확정 → 구매 근거 p50이 약 100ms 줄었지만 두 회차 모두 Kafka보다 느렸고, **메시지가 없을 때 업무 DB 서버 전체의 초당 `SELECT`가 약 1,400건이 됐다**(같은 스택의 Kafka 조건 약 42건의 약 33배, 200ms 조건의 약 5.5배 — 공통 백그라운드 조회가 포함된 스택 전체 비율). 즉 측정한 범위에서는 주기를 줄여 얻은 지연 감소가 업무 DB 조회 증가와 맞바뀌었고, 스레드는 원인이 아니었다(초당 2주문에서 소비 스레드는 대부분 쉰다). 브로커 쪽 소비자는 연결을 열고 기다리다 메시지가 오면 바로 받는 구조(Kafka long-poll·RabbitMQ push·Redis `BLOCK`)라 업무 DB를 폴링하지 않는다고 보지만, 이 추가 실험은 Kafka만 쟀고 RabbitMQ·Redis Streams 조건의 DB 조회량은 재지 않았다. 20ms에서도 Kafka보다 느린 나머지 원인(행마다 커서·점유 UPDATE, DB 경합 등)도 분리하지 않았다. 20ms보다 짧은 주기와 더 높은 부하는 재지 않았다. Kafka 회차 2의 HTTP p95 144ms는 다른 회차보다 높지만 완료 시간·구간 지연은 회차 1과 범위가 겹친다.

**추가: 같은 키 순서 위반 검사(결정 204 F)**(2026-11-18~19)

질문 — 부하 중에 같은 소비 그룹이 같은 키(주문번호)의 이벤트를 발행 순서대로 처리했는가. 수집기가 같은 (소비 그룹, 발행 모듈, 토픽, 키) 안에서 Outbox `id` 순서와 `processed_event.id` 순서를 이어, 처리 순서가 줄어드는 이웃 쌍을 위반으로 센다. 실제로 비교한 이웃 쌍 수(`pairs`)도 남긴다 — 0이면 위반 0이 아무것도 증명하지 않는다. 한계: `processed_event.id`는 커밋 순서가 아니라 Inbox 행을 넣을 때의 할당 순서다. 같은 키를 한 곳에서 차례로 처리하면 둘이 같지만, 처리가 겹치면 어긋날 수 있어 겹친 처리를 항상 잡지는 못한다.

결과 — **측정한 흐름에는 검사할 대상이 없었다.** 4개 기술 모두 위반 0이었지만 구매 여정의 5개 소비 그룹 모두 `pairs` 0(키 120개 = 이벤트 120건)이었다. 같은 주문에 이벤트를 더 만들려고 부하에 환불(`--load-refund-every`)을 넣어도 새로 생긴 이벤트(`LicenseSuspensionRequested`·`LicenseSuspended`·`RefundExecutionRequested`)는 각각 다른 소비 그룹(`license-suspension`·`order-refund-suspension`·`payment-refund-execution`)이 받아 8개 그룹 모두 `pairs` 0이었다(Kafka, 환불 15건). 측정한 구매·환불 흐름에서는 이벤트 종류마다 소비 그룹이 달라, 한 그룹이 같은 키의 이벤트를 두 번 이상 받지 않았다. 시스템 전체가 그런 것은 아니다 — 예를 들어 Review의 `StudioEventListener`는 한 그룹에서 심사 요청과 철회 요청을 함께 받는다(이 흐름은 부하에 넣지 않았다). 서로 다른 그룹 사이의 순서(예: 정지 결과 뒤에 환불 실행)는 어느 브로커도 보장하지 않으며, 이 흐름은 상태 기계(환불은 `LicenseSuspended`를 받은 뒤에야 다음 단계)로 맞춘다.

또 격리 스택에서는 환불이 끝나지 않는다: 모의 PG(`SIMULATED`)에는 환불 취소 구현이 없고(`PortOneRefundCancellationGateway`만 있음) 환불 실행이 기본으로 꺼져 있어(`PAYMENT_REFUND_EXECUTION_ENABLED:false`) `order_refund`가 `PENDING_PAYMENT_REFUND`, `refund_execution`이 `PENDING`에 머문다(15건 전부). 측정은 환불 요청 거절만 무효로 보고 미완료는 진단(`refund_diagnosis`)으로 남긴다.

해석 — 같은 키 순서(결정 202)는 **부하 측정이 아니라 기술마다 실제 브로커 통합 테스트로만 확인했다**(키 6개 × 30건이 큐·스트림 3개에 나뉘어도 키마다 보낸 순서대로 한 번씩, 같은 그룹 인스턴스 둘, 점유 이전 — [PR #210](https://github.com/tlswltjq/esd-platform/pull/210)·[#211](https://github.com/tlswltjq/esd-platform/pull/211)·[#212](https://github.com/tlswltjq/esd-platform/pull/212)·[#215](https://github.com/tlswltjq/esd-platform/pull/215)). 측정으로 보려면 한 그룹이 같은 키의 여러 이벤트를 받는 흐름(예: 심사 요청 뒤 철회)이나 합성 부하가 필요하다. 같은 회차들의 재전달 차단 수(`stove_inbox_duplicates_total`)는 4개 기술 모두 구매 여정 그룹에서 0, 상품 출시 준비 단계의 `catalog-project-release` 1건이었다.

<a id="messaging-comparison-plan"></a>
**다음 측정 계획 — 가설과 반대 시나리오**([결정 210](decisions.md#messaging-comparison-hypotheses), 측정 전 고정)

Kafka가 이 MSA에 맞는다는 가설은 아래 네 특성에서 세운다. 특성마다 그것이 드러나는 시나리오와, 대체 기술이 이길 것으로 예상하는 반대 시나리오를 같은 조건으로 잰다. 예상과 다른 결과도 그대로 적는다.
1. 생산자를 바꾸지 않고 소비자만 추가한다(그룹마다 독립 offset).
2. 새 서비스·수정된 서비스가 과거 이벤트를 재처리한다(로그 보존 + offset 되감기).
3. 소비자가 오래 멈춰도 디스크 로그에 쌓였다가 회복한다.
4. 소비 인스턴스를 늘리면 브로커가 파티션을 나눠 준다(그룹 리밸런스).

| 시나리오 | 하는 일 | 잴 것 | 측정 전 예상 |
|---|---|---|---|
| S1 새 소비 서비스와 초기 적재(특성 1·2) | `OrderPaid` 1만 건을 쌓은 뒤 새 소비 그룹을 붙여 처음부터 읽음 | 다 받는 시간, 누락, 생산자 변경 여부, 브로커 저장량 증가 | Kafka·Redis는 생산자 변경 없이 전부. RabbitMQ 큐는 붙기 전 메시지 0건(재발행 없이는 실패). 브로커 없음은 받지만 생산 모듈 DB를 직접 읽음 |
| S2 버그 수정 뒤 과거 재반영(특성 2) | 소비자가 틀린 값을 저장하게 해 1천 건 처리 → 수정·Inbox 정리 → 그 시점부터 다시 읽음 | 절차 단계 수, 걸린 시간, 결과 정확성 | Kafka·Redis·브로커 없음은 위치 되돌리기. RabbitMQ 큐는 재발행 기능 없이 불가 |
| S3 소비자 1시간 중단 뒤 회복(특성 3) | License를 멈춘 채 초당 N건(가정한 규모) 발행, 1시간 뒤 재개 | 브로커 메모리·디스크, 생산 쪽 Outbox `PENDING`, 다 처리하는 시간, 유실 | Kafka는 디스크, 생산자 영향 없음. RabbitMQ는 한도에서 생산자를 막아 Outbox 증가. Redis는 메모리 한도에서 발행 거절. 유실은 모두 0(Outbox) |
| S4 소비 인스턴스 1 → 3 → 6(특성 4, 결정 204 C) | 포화 부하에서 인스턴스를 늘림, 하나를 죽임 | 처리량, 인스턴스별 몫의 고르기, 인계 시간 | Kafka는 파티션 수까지 증가·자동 분배. RabbitMQ는 한 대에 몰릴 수 있음. 브로커 없음은 그대로 |
| S5 독 메시지 1건(반대) | 키 A가 계속 실패, 같은 분할의 키 B 지연을 봄 | B의 지연 | Kafka는 재시도(1·2·4초) 동안 같은 파티션의 B도 약 7초 멈춤. 다른 기술도 같은 분할이면 비슷한지 확인 |
| S6 저부하 지연·운영 비용(반대, 결정 204 E) | 초당 2건에서 지연과 브로커 컨테이너 메모리·CPU·디스크 | 지연, 자원 | 지연은 E12처럼 차이 없음. 자원은 Redis·브로커 없음이 가장 적음 |
| S7 브로커 재시작(결정 204 D) | 부하 중 브로커 강제 종료 → 재시작 | 발행 정지 시간, 복구 시간, 유실·중복 반영 | Redis는 영속 설정(AOF)에 따라 갈림 — 설정을 조건으로 명시 |

**RabbitMQ Streams(Super Streams) 행의 측정 전 예상**([결정 211](decisions.md#rabbitmq-streams-comparison), 측정 전 고정) — S1 생산자 변경 없이 전부(소비자가 offset `first`부터). S2 offset·시각으로 되돌리기. S3 디스크 로그라 생산자 영향 없음(classic queue와 다름). S4 분할 수까지 늘고 단일 활성 소비자가 분할을 인스턴스에 나눠 줌. S5 같은 분할이면 Kafka와 비슷하게 멈춤. S6 지연은 차이 없음, 디스크는 classic queue보다 큼. S7 디스크 로그라 유실 0, 복구 시간은 잰다. 이 행은 Streams adapter가 공통 계약 테스트를 통과한 뒤 잰다.

공통: 결정 204 합격 조건(유실·중복 반영·순서 위반 0), 조건당 2회 A→B→A, 측정 전 공통 계약 테스트(플랫폼 T36) 통과. 실제 부하는 초당 2주문이라 S3·S4는 가정한 규모임을 결과에 적는다. 재처리(S1·S2)는 기술과 무관하게 Inbox(`processed_event`)가 이미 처리한 `eventId`를 건너뛰므로, 같은 그룹으로 재반영할 때는 Inbox 정리 절차를 함께 잰다.

<a id="messaging-s6"></a>
**S6 결과 — 저부하 지연과 운영 비용**(2026-11-22, 측정 [PR #222](https://github.com/tlswltjq/esd-platform/pull/222), 도구 [PR #221](https://github.com/tlswltjq/esd-platform/pull/221))

조건 — E12 평시와 같은 격리 스택·부하(초당 2주문 60초, 예열 10초, 구매자 20, 병렬도 3)에 `verify-jib.py --measure`가 회차마다 브로커·업무 MySQL 컨테이너의 `docker stats`(2초 간격)와 데이터 경로 `du`(부하 직전·직후)를 더했다(코드 `8577a18a` = main `7689b111` + RabbitMQ Streams adapter·하네스). 다섯 방식 Kafka → RabbitMQ → RabbitMQ Streams → Redis Streams → 브로커 없음 → 역순, 조건당 2회, 16:58~17:50에 이어 돌았다. 같은 호스트의 다른 컨테이너는 모두 멈춘 상태였다. RabbitMQ 두 구성은 같은 이미지(`rabbitmq:4.1-management-alpine`)이고 Streams 회차만 stream 플러그인을 켰다. 유휴 = 부하 전 10초, 부하 = 부하 드라이버 실행 구간(기동·예열 포함).

**결과** — 10회 모두 유효(120주문 완료, 실패 0, 표본 실패·누락 0, 디스크 읽기 오류 0). 값은 회차 1 / 회차 2.

| 지표 | Kafka | RabbitMQ | RabbitMQ Streams | Redis Streams | 브로커 없음 |
|---|---|---|---|---|---|
| 결제 확정 → 구매 근거 p50 | 268 / 228ms | 246 / 258ms | 261 / 288ms | 253 / 243ms | **453 / 463ms** |
| 결제 확정 → 구매 근거 p95 | 394 / 410ms | 378 / 386ms | 466 / 445ms | 319 / 404ms | **652 / 653ms** |
| 주문 생성 → 구매 근거 p50 | 1050 / 1031ms | 965 / 1025ms | 984 / 1012ms | 1031 / 1026ms | **1290 / 1285ms** |
| HTTP p95(대조군) | 86 / 99ms | 94 / 106ms | 96 / 125ms | 105 / 101ms | 86 / 85ms |
| 브로커 CPU 평균 유휴 → 부하(최대) | 8.7 → 13.1%(31.8) / 10.5 → 15.7%(61.7) | 15.0 → 25.8%(87.7) / 29.7 → 37.0%(99.7) | 54.4 → 33.2%(102.4) / 41.5 → 31.2%(87.9) | 2.2 → 3.9%(6.5) / 2.2 → 4.3%(7.3) | — |
| 브로커 메모리 부하 최대 | 442 / 390MiB | 172 / 170MiB | 169 / 164MiB | **6 / 5MiB** | — |
| 브로커 디스크 증가(부하 구간) | 1.2 / 1.2MB | 약 0 / 약 0 | 0.8 / 0.8MB | 2.7 / 2.7MB | — |
| 업무 MySQL CPU 평균 부하 | 16.4 / 15.5% | 15.5 / 15.3% | 15.3 / 15.8% | 14.7 / 15.1% | **38.9 / 39.8%** |
| 업무 MySQL 초당 조회 유휴 / 부하 | 42 / 149, 42 / 148 | 42 / 149, 42 / 148 | 42 / 147, 41 / 147 | 42 / 148, 42 / 148 | **252 / 345, 252 / 346** |
| 업무 MySQL 디스크 증가(부하 구간) | 4.0 / 4.0MB | 4.0 / 3.9MB | 4.0 / 4.0MB | 3.9 / 3.9MB | **12.6 / 12.5MB** |

Kafka 컨테이너는 Store가 언제나 Kafka로 받아 모든 회차에 떠 있다. Kafka가 아닌 회차에서 그 CPU는 부하 평균 2.0~2.4%, 메모리 최대 308~313MiB였다(표의 Kafka 열에 넣지 않았다).

**해석·한계**
- 지연: 측정 전 예상대로 네 브로커의 결제 확정 → 구매 근거 p50은 228~288ms에 섞인다. 같은 조건 두 회차 차이(Kafka 40ms, RabbitMQ Streams 27ms)가 기술 사이 차이만큼 커서 순서가 서지 않는다. 원칙 9에 따라 "이 조건에서 차이 없음"까지만 말한다. 브로커 없음은 약 1.8배 느리다(E12와 같다).
- 앞선 8회(아래 "이전 회차")에서 보인 Redis < RabbitMQ < Kafka 순서는 이 10회에서 재현되지 않았다. 조건당 2회의 순서는 결론에 쓰지 않는다.
- 자원: Redis Streams 컨테이너가 가장 적다(메모리 약 6MiB, CPU 약 4%). 브로커 없음은 브로커 컨테이너가 없는 대신 업무 MySQL이 그 몫을 진다 — 부하 CPU 약 2.5배, 초당 조회 약 2.3배(유휴 약 6배), 부하 구간 디스크 증가 약 3배. 예상("Redis·브로커 없음이 가장 적음")은 Redis만 맞았고, 브로커 없음은 비용이 업무 DB로 옮겨 갔다.
- 예상 밖: 두 RabbitMQ 구성 모두 CPU가 Kafka보다 높고 유휴에서도 15~54%다. 같은 이미지의 두 구성(큐 방식이 다름)이 비슷하게 높아 큐 토폴로지보다 브로커·이미지 쪽 원인으로 보이나(management 플러그인 통계 수집 추정) 확인하지 않았다. 확인 전에는 기술의 성질로 일반화하지 않는다.
- 메모리는 cgroup 사용량이라 페이지 캐시가 섞인다. Kafka는 이미지 기본 힙(설정하지 않음)이라 값이 구성에 따라 크게 달라진다. 디스크 증가는 120주문의 부하 구간 기준이고 보존 기간·압축 설정에 따라 달라진다.
- 표본 수가 적다(유휴 3개, 부하 23~25개). 최댓값은 순간값이라 비교에 평균을 먼저 쓴다.

이전 회차(2026-11-22 10:34~12:31, [PR #221](https://github.com/tlswltjq/esd-platform/pull/221)) — 네 방식 8회, 도구 수정 전(`a483755f`: 디스크 증가에 수집 단계가, DB 부하 구간에 표본 종료 대기가 섞임), 같은 호스트에 무관한 컨테이너 하나가 떠 있었다. 결제 확정 → 구매 근거 p50 Kafka 267/279·RabbitMQ 240/242·Redis Streams 223/221·브로커 없음 460/472ms, 자원 경향(Redis 최소, 브로커 없음은 업무 MySQL CPU 약 2.5배, RabbitMQ 유휴 CPU 26~47%)은 이 10회와 같다. 지연 순서만 재현되지 않아, 위 표가 이 결과를 대신한다.

<a id="messaging-s5"></a>
**S5 결과 — 독 메시지 1건**(2026-11-22, [PR #222](https://github.com/tlswltjq/esd-platform/pull/222))

조건 — 전체 스택이 아니라 adapter 수준에서 잰다(업무 흐름에는 계속 실패하는 키를 넣을 경로가 없고, 뒤 메시지가 막히는지는 adapter의 전달 방식이 정한다). 공통 계약 테스트(`MessagingContractTest`)의 S5 측정이 실제 브로커·MySQL에서 운영 재시도 간격(1·2·4초, `InPlaceDelivery.RETRY_DELAYS`; Kafka는 운영 `DefaultErrorHandler`)으로 구독하고, 계속 실패하는 키 A → 같은 분할의 키 B → 다른 분할의 키 C를 차례로 발행해 각 메시지가 처음 처리되기까지의 시간을 잰다. 분할은 adapter마다 3개(브로커 없음은 (그룹, 토픽)마다 커서 하나), 인스턴스 1개, 같은 분할·다른 분할 키는 각 adapter의 배정 함수로 고른다. 조건당 2회.

| 방식 | A 격리까지 | 같은 분할 B 첫 처리 | 다른 분할 C 첫 처리 |
|---|---|---|---|
| Kafka(리스너 동시성 1, 운영 기본) | 7330 / 7340ms | 7683 / 7704ms | **7682 / 1158ms** |
| RabbitMQ | 7339 / 7338ms | 7294 / 7284ms | 148 / 164ms |
| RabbitMQ Streams | 7362 / 7365ms | 7234 / 7235ms | 148 / 154ms |
| Redis Streams | 7146 / 7128ms | 7116 / 7117ms | 26 / 17ms |
| 브로커 없음 | 7257 / 7232ms | 7153 / 7182ms | — (분할 하나) |
| (확인 실험) Kafka 동시성 3 | 7568ms | 7711ms | 168ms |

**해석·한계**
- 측정 전 예상대로 모든 방식에서 같은 분할의 뒤 메시지는 독 메시지의 재시도(최초 + 1·2·4초) 동안 약 7초 멈춘다. 순서를 지키려고 제자리에서 재시도하는 설계(결정 155·206)의 공통 비용이고, 기술 사이 차이는 없다.
- **예상 밖**: Kafka는 다른 파티션의 메시지도 멈췄다(7.7초 또는 1.2초). 리스너 동시성이 설정되지 않아(Spring Boot 기본 1) 소비 스레드 하나가 파티션 3개를 맡고, `DefaultErrorHandler`의 재시도 대기가 그 스레드를 막기 때문이다 — 동시성을 파티션 수(3)로 바꾼 확인 실험에서 다른 파티션은 168ms였다. 1.2초와 7.7초를 가르는 조건(가져온 묶음에 C가 있었는지로 추정)은 확인하지 않았다. 다른 adapter는 분할마다 소비자를 따로 둔다(RabbitMQ 큐마다 컨테이너, Redis 스트림마다 스레드, Streams 연결마다 소비자). 따라서 측정 당시 운영 구성에서는 인스턴스 하나에서 한 키의 독 메시지가 그 소비 그룹의 모든 키를 최대 약 7초 멈췄다. 이후 [결정 212](decisions.md#kafka-listener-concurrency)로 기본 동시성을 파티션 수(3)로 바꿨다.
- adapter 수준 측정이라 업무 여정 전체 지연이 아니라 "뒤 메시지가 처음 처리되기까지"다. 인스턴스가 여럿이면 분할이 인스턴스에 나뉘어 결과가 달라질 수 있다(S4에서 본다).

<a id="messaging-s7"></a>
**S7 결과 — 브로커 재시작**(2026-11-22, [PR #222](https://github.com/tlswltjq/esd-platform/pull/222))

조건 — S6와 같은 스택·부하(초당 2주문 60초)에서 부하 드라이버 시작 약 40초 뒤 고른 브로커 컨테이너를 `docker compose kill`로 강제 종료하고 약 10초 뒤 `docker compose start`(하네스 `--restart-broker-at 40 --restart-broker-down 10`). 브로커 영속 설정: Kafka 로그 디스크, RabbitMQ durable 큐·persistent 메시지, Streams 디스크 로그, Redis AOF `everysec`. 브로커 없음은 브로커가 없어 해당 없음. 장애 한가운데에서 업무 DB 세션·트랜잭션과 order Hikari 지표를 남겼다(`restart-diagnosis.txt`). 조건당 2회.

| 방식 | 유효 | HTTP 실패(주문 요청) | 완료 / 접수 | 결제 확정 → 구매 근거 p95 / 최대 | Inbox 재전달 차단 |
|---|---|---|---|---|---|
| Kafka | 0 / 2 | **39 / 45건** | 81 / 81, 75 / 75 | 2245 / 27677, 2526 / 28532ms | 1 / 1 |
| RabbitMQ | 1 / 2 | 0 / **5건** | 120, 115 / 115 | 1089 / 20886, 1945 / 21155ms | 1 / 1 |
| RabbitMQ Streams | 2 / 2 | 0 / 0 | 120 / 120 | 1135 / 32346, 1850 / 4952ms | 1 / 6 |
| Redis Streams | 2 / 2 | 0 / 0 | 120 / 120 | 1479 / 11527, 1658 / 11601ms | 1 / 1 |

**해석·한계**
- 접수된 주문은 모든 방식에서 장애 뒤 전부 처리됐다(미완료 0, 유실 0). 재시작 뒤 다시 받은 메시지는 Inbox가 걸러 중복 반영 0이다. 장애 동안 쌓인 메시지가 회복 뒤 처리되며 최대 지연이 5~33초로 늘었다.
- **예상 밖 — 브로커 장애가 고객 주문 실패로 번졌다**(Kafka 2회 모두, RabbitMQ 1회). 장애 중 진단에서 order의 InnoDB 트랜잭션 다수가 `insert into outbox_event … LOCK WAIT` 상태였고, 주문 요청이 잠금을 기다리며 DB 연결을 쥐다가 풀 대기 시간 초과(`HikariPool … createTimeoutException`)로 500이 났다. Outbox 릴레이는 한 트랜잭션 안에서 `PENDING` 행을 `idx_outbox_status (status, id)` 범위로 `FOR UPDATE SKIP LOCKED` 잠근 채 브로커 확인을 기다리므로, 그 범위 끝의 간격 잠금이 새 `PENDING` 행 INSERT를 막는 것으로 본다(추정 — 잠금 보유 트랜잭션과의 대응은 재현 테스트로 확인한다). 실패 건수는 확인 대기 상한과 함께 커진다: Kafka(producer 대기를 따로 두지 않아 기본 `delivery.timeout.ms` 120초) 39·45건, RabbitMQ(확인 10초 상한) 0·5건. RabbitMQ Streams(같은 10초 상한)·Redis가 0건인 이유는 확인하지 않았다. 이것은 기술의 성질이 아니라 **Outbox 릴레이의 결함**으로 보고 따로 고친다(플랫폼 T37). 고친 뒤 S7을 다시 잰다.
- 컨테이너 강제 종료 한 번, 10초 중단 한 조건이다. 긴 중단(S3)과 클러스터 노드 장애는 재지 않았다.

<a id="messaging-s7-rerun"></a>
**S7 재측정 — Outbox 릴레이 수정 뒤**(2026-11-23, [PR #235](https://github.com/tlswltjq/esd-platform/pull/235))

조건 — 위 S7과 같은 스택·부하·강제 종료(`--restart-broker-at 40 --restart-broker-down 10`)에 [D-060](defects.md#d-060) 수정([결정 215](decisions.md#outbox-relay-lock-hold): 릴레이 트랜잭션 READ COMMITTED, PR #228)만 달라졌다. 순서는 Kafka → RabbitMQ → Streams → Redis → Redis → Streams → RabbitMQ → Kafka(A→B→A), 조건당 2회. 측정 동안 같은 호스트에서 다른 작업(서브에이전트·테스트·빌드)을 돌리지 않았다(시작 전 컨테이너 0·1분 부하 0.19, 전후 `measure_guard` 동일). 같은 날 앞서 다른 작업과 겹쳐 잰 5회는 버렸다.

| 방식 | 유효 | HTTP 실패(주문 요청) | 완료 / 접수 | 결제 확정 → 구매 근거 p95 / 최대 | 주문 생성 → 구매 근거 p95 | Inbox 재전달 차단 |
|---|---|---|---|---|---|---|
| Kafka | 2 / 2 | **0 / 0** (이전 39 / 45) | 120 / 120, 120 / 120 | 2461 / 29518, 2187 / 29185ms | 29176, 28605ms | 1 / 1 |
| RabbitMQ | 2 / 2 | **0 / 0** (이전 0 / 5) | 120 / 120, 120 / 120 | 1030 / 1063, 1743 / 21055ms | 19320, 16132ms | 1 / 1 |
| RabbitMQ Streams | 2 / 2 | 0 / 0 | 120 / 120, 120 / 120 | 1186 / 1268, 1177 / 32077ms | 33245, 33350ms | 1 / 2 |
| Redis Streams | 2 / 2 | 0 / 0 | 120 / 120, 120 / 120 | 1871 / 22742, 10891 / 22626ms | 23160, 20948ms | 1 / 1 |

실제 중단은 8회 모두 10.3~10.4초였다.

**해석·한계**
- 브로커 장애가 고객 주문 실패로 번지던 현상은 네 방식 모두 사라졌다(Kafka 39·45건 → 0). 원인을 릴레이의 간격 잠금으로 본 진단(D-060)과 맞는다. 주문 요청은 장애와 무관하게 받고, 메시지는 Outbox에 쌓였다가 회복 뒤 나간다.
- 접수된 주문은 모두 처리됐고(미완료 0), 재전달은 Inbox가 걸러 중복 반영 0이다.
- 장애 동안 쌓인 메시지가 회복 뒤 처리되므로 지연 꼬리는 남는다. "주문 생성 → 구매 근거" p95는 16~33초로, 장애 구간에 만들어진 주문이 회복을 기다린 시간이 들어 있다. "결제 확정 → 구매 근거" 최대는 대부분 21~32초다. RabbitMQ 1회차(최대 1.06초)와 Streams 1회차(1.27초)는 회복 뒤 처리할 메시지가 꼬리에 걸리지 않은 경우로 보인다(추정 — 회차마다 장애 시점에 어느 단계의 메시지가 있었는지는 기록하지 않았다).
- Redis 2회차의 "결제 확정 → 구매 근거" p95(10.9초)는 1회차(1.9초)와 크게 다르다. 조건당 2회라 이 차이를 기술 차이로 읽지 않는다.
- 회복 시간(브로커 재시작 → 쌓인 메시지 소진) 자체를 따로 재지는 않았다. 기술 사이 회복 속도 비교는 긴 중단(S3)에서 본다.

<a id="messaging-s4"></a>
**S4 결과 — 소비 인스턴스 1 → 3 → 6**(2026-11-24, [결정 218](decisions.md#s4-adapter-level), 하네스 [PR #238](https://github.com/tlswltjq/esd-platform/pull/238), 기록 [PR #241](https://github.com/tlswltjq/esd-platform/pull/241))

조건 — adapter 수준(공통 계약 테스트 `MessagingContractTest`의 S4 측정, 실제 브로커·MySQL). 회차마다 새 그룹·토픽에 같은 그룹 구독을 N개(인스턴스) 붙이고 메시지 6000건(키 600개를 돌려 씀)을 쌓은 뒤 동시에 처리를 시작해 다 비우는 시간을 잰다. 시험용 소비자는 **인스턴스마다 한 번에 한 건, 건당 20ms**만 처리한다(인스턴스 하나의 처리 능력을 흉내 낸 가정 — 상한 초당 50건). 분할 6, 인스턴스 1·3·6, 인계 회차는 인스턴스 3개에서 3분의 1을 처리한 뒤 인스턴스 하나를 **정상 종료**(구독 닫기)하고, 그 인스턴스가 받던 키가 다른 인스턴스에서 다시 처리되기까지의 시간을 키마다 잰다. 확인 조건은 분할 3·인스턴스 6. 순서 A→B→A, 조건당 2회(20회), 측정 동안 같은 호스트에서 다른 작업 없음(시작 전 컨테이너 0·1분 부하 0.00). 20회 모두 유효(쌓는 동안 인스턴스 사이 이동 0, 누락 0). `measure_guard after`는 처음에 Testcontainers 정리 컨테이너(`testcontainers-ryuk-…`)가 스스로 지워지기 전이라 남음으로 잡았고, 다시 대조해 실행 전과 같음을 확인했다.

| 방식 | 초당 처리(인스턴스 1 / 3 / 6) | 인스턴스별 몫(6개) | 인계 시간 최대(키 수) | 분할 3·인스턴스 6 |
|---|---|---|---|---|
| Kafka | 50 / 98 / 98 | `[2960, 3040, 0, 0, 0, 0]` | 45.8초(296) | 75 / s, `[2050, 0, 0, 3950, 0, 0]` |
| RabbitMQ | 50 / 50 / 50 | `[6000, 0, 0, 0, 0, 0]` | 15.6초(600) | 50 / s, 한 인스턴스 |
| RabbitMQ Streams | 50 / 149 / 279(2회차 276) | `[1000 × 6]` | 6.1초(재전달 4) | 133 / s, `[2000, 2000, 2000, 0, 0, 0]` |
| Redis Streams | 50 / 50 / 50 | `[6000, 0, 0, 0, 0, 0]` | 13.1초 | 50 / s, 한 인스턴스 |
| 브로커 없음 | 36 / 36 / 37 | 한 인스턴스 | — (닫은 인스턴스가 받은 메시지 없음) | 36 / s, 한 인스턴스 |

두 회차의 값은 방식마다 거의 같았다(Kafka 몫·인계는 같은 값, Streams 6개 279·276).

**해석·한계**
- **분할을 인스턴스에 고르게 나눈 것은 RabbitMQ Streams뿐이다.** 분할 수까지 늘고(6개 279/s, 분할 3이면 세 인스턴스만 2000건씩 133/s) 단일 활성 소비자가 분할을 인스턴스에 나눠 준다는 측정 전 예상과 맞는다.
- **Kafka는 측정 전 예상(파티션 수까지 증가·자동 분배)과 달리 2배에서 멈췄다.** 인스턴스마다 소비자를 3개 띄우는 운영 설정([결정 212](decisions.md#kafka-listener-concurrency), 동시성 = 파티션 수 3)에서는 소비자 9·18개가 파티션 6개를 나누며 두 인스턴스가 파티션을 다 가져가고 나머지는 하나도 받지 못했다. 파티션 배정이 인스턴스가 아니라 소비자(스레드) 단위이기 때문으로 본다(추정 — 배정 전략·멤버 순서는 기록하지 않았다). 이 측정은 인스턴스마다 한 번에 한 건이라는 가정이라 몰림이 곧 처리량 손실로 나타난다. 실제 앱에서 한 인스턴스의 스레드 셋이 정말 병렬로 처리한다면 손실은 이보다 작다. 인스턴스를 늘려 처리량을 키우려면 동시성·배정 전략을 다시 볼 일이다(따로 정한다).
- **RabbitMQ·Redis Streams는 한 인스턴스가 모든 분할을 차지해 인스턴스를 늘려도 처리량이 그대로다.** RabbitMQ는 "한 대에 몰릴 수 있다"는 예상과 맞고, Redis도 같은 모습이다. 두 adapter 모두 분할마다 한 소비자만 처리하게 해 같은 키 순서를 지키는 방식(결정 202)이 먼저 붙은 인스턴스에 분할을 몰아 준 것으로 본다(추정). 다른 인스턴스는 대기 소비자로 남아, 닫히면 이어받았다(인계 13~16초).
- **브로커 없음은 커서 하나라 늘려도 그대로다**(예상과 같음). 폴링 비용으로 상한(50/s)보다 낮은 36/s다.
- 인계는 정상 종료에서 Streams 6초, Redis 13초, RabbitMQ 16초, Kafka 46초였다. 프로세스 강제 종료(세션·lease 만료를 기다리는 경우)는 재지 않았다.
- adapter 수준 측정이라 업무 여정 전체의 처리량이 아니다. 인스턴스별 처리 한도(한 번에 한 건·20ms)는 가정이다. 인스턴스는 한 JVM 안의 구독이라 CPU를 나눠 쓴다.
- 원자료: 회차별 JSON은 PR #241 본문, 회차 파일은 실행 호스트의 `esd-run-archive/s4-2026-11-24/`.

<a id="messaging-s3"></a>
**S3 결과 — 소비자 장기 정지 뒤 회복, 1회차만**(2026-11-25, [결정 222](decisions.md#s3-adapter-level-limits), 하네스 [PR #242](https://github.com/tlswltjq/esd-platform/pull/242), 기록 [PR #250](https://github.com/tlswltjq/esd-platform/pull/250))

조건 — adapter 수준(공통 계약 테스트 `MessagingContractTest`의 S3 측정, `-Pstove.contract.s3=true`, 코드 main `5fed9d91`). 브로커 컨테이너 메모리 한도 1GiB(모두 같게). Kafka 힙 512MB. RabbitMQ·Streams 메모리 경보 0.4(약 410MiB, `total_memory_available_override_value` 1GiB). Streams 보존 기간 10년. Redis `maxmemory 512mb`·`noeviction`·AOF `everysec`. 구독을 멈춘 채 1KB 메시지 60만 건(키 600개)을 최대 속도로 순서대로 발행하고, 구독을 재개해 다 받을 때까지 잰다. 같은 호스트에서 다른 작업 없음(`measure_guard` 전후 대조). 계획은 다섯 방식 × 2회(A→B→A)였으나 [결정 228](decisions.md#messaging-comparison-closure)로 1회차 4종에서 멈췄다. 1회차 브로커 없음은 발행 중 세션 재시작으로 두 번 끊겨 결과가 없다.

| 지표 | Kafka | RabbitMQ | RabbitMQ Streams | Redis Streams |
|---|---|---|---|---|
| 발행 성공 / 시도 | 600,000 / 600,000 | 600,000 / 600,000 | 600,000 / 600,000 | **442,150 / 442,250**(연속 100건 실패로 멈춤) |
| 첫 발행 실패 | — | — | — | 442,150번째, `OOM command not allowed when used memory > 'maxmemory'` |
| 발행 시간(초당) | 205.6초(약 2,920/s) | 338.7초(약 1,770/s) | 224.9초(약 2,670/s) | 76.8초(약 5,760/s) |
| 생산자 차단 | 없음 | **없음** | 없음 | 없음(거절) |
| 쌓은 뒤 컨테이너 메모리(최대) | 1,022.9MiB(1,024.0) | 1,019.6MiB(1,021.6) | 856.1MiB(858.2) | 534.7MiB(536.8) |
| 쌓은 뒤 데이터 디스크 | 687MiB | 887MiB | 746MiB | 75MiB |
| 재개 → 첫 수신 | 458ms | 265ms | 164ms | 받지 못함 |
| 재개 → 다 받음(초당) | 226.1초(약 2,650/s) | 264.1초(약 2,270/s) | 285.6초(약 2,100/s) | **진척 없음**(2분 동안 0건, `stalled`) |
| 유실 / 중복 | 0 / 0 | 0 / 0 | 0 / 0 | 받지 못한 성공분 442,150 / 0 |
| 재개 중 adapter 오류 로그 | 0 | 0 | 0 | 360(첫 오류 `RedisStreamsSubscriptions` OOM) |

**해석·한계**
- Kafka·RabbitMQ·Streams는 한도를 넘는 양을 모두 받아 쌓았고, 재개 뒤 유실·중복 없이 다 처리했다.
- **예상 밖 — RabbitMQ classic queue는 생산자를 막지 않았다.** 측정 전 예상은 "한도에서 생산자를 막아 Outbox 증가"였다. 메모리 경보(약 410MiB)를 넘는 양을 넣었는데 발행 호출 10초 상한에 한 번도 걸리지 않았고, 데이터 디스크가 887MiB로 가장 컸다. 메시지가 디스크로 넘어간 것으로 보이나 경보 발생 여부와 페이징 지표는 기록하지 않았다(추정).
- **Redis Streams는 `maxmemory`에서 발행을 거절했고, 재개도 하지 못했다.** 예상한 "메모리 한도에서 발행 거절"은 맞았다. 재개 뒤에는 adapter의 소비 점유용 쓰기(잠금 `SET`)가 같은 OOM으로 거절돼 2분 동안 한 건도 받지 못했다(`used_memory` 536,946,352 ≥ `maxmemory` 536,870,912). 표의 "받지 못한 성공분"은 브로커에서 지워졌다는 뜻이 아니다. `noeviction`이라 지우지 않는 설정이고, 메모리를 비운 뒤 받을 수 있는지는 재지 않았다. 실제 시스템에서는 발행이 거절된 행이 Outbox `PENDING`으로 남는다(관계로 읽은 것, 직접 재지 않음).
- 메모리는 cgroup 사용량이라 페이지 캐시가 섞인다. Kafka가 한도에 붙은 것은 로그 파일의 페이지 캐시로 보인다(추정). 조건당 1회이고 브로커 없음이 빠져, 방식 사이 순서나 배수를 결론으로 쓰지 않는다. 업무 여정 전체가 아니라 adapter 수준이다.
- 이 결과를 낸 adapter 넷과 하네스는 [결정 227](decisions.md#kafka-only-messaging)로 지웠다. 지금 코드로는 재현할 수 없다. 회차 파일(결과 JSON 4개, `measure_guard` 전후 기록)은 실행 호스트의 `esd-run-archive/s3-2026-11-25/`에만 있다.

- 원자료: 8회차의 결과 JSON 원문은 [PR #213](https://github.com/tlswltjq/esd-platform/pull/213), 폴링 주기 6회차는 [PR #214](https://github.com/tlswltjq/esd-platform/pull/214), 순서 검사 회차는 [PR #216](https://github.com/tlswltjq/esd-platform/pull/216), S6 요약 JSON은 이전 8회 [PR #221](https://github.com/tlswltjq/esd-platform/pull/221)·재측정 10회 [PR #222](https://github.com/tlswltjq/esd-platform/pull/222) 본문에 그대로 옮겼다. 회차 폴더(`runs/messaging-measure-*`)는 실행 호스트에만 있다.

---

<a id="kafka-baseline"></a>
## E13. Kafka 단일 구현의 성능·안정성 기준선 (측정 계획·지표·벤치마크 계약, 2026-11-26)

**질문** — 지금 앱이 Kafka로 실제 업무를 처리할 때 이 환경에서 안정적으로 감당하는 부하 구간은 어디까지이고, 포화·장애·복구에서 무엇이 먼저 무너지는가. Kafka 자체의 최대 성능을 재는 실험이 아니다([결정 227](decisions.md#kafka-only-messaging)). 이 절은 측정 전에 고정하는 정의다. 결과는 측정 PR이 아래에 더한다(플랫폼 T39).

**정본 나눔** — 부하 조건과 단계(Smoke → 탐색 → 정식 → 장애)는 [결정 230](decisions.md#benchmark-load-conditions), 지속 가능 판정식과 최대 지속 처리량 확정은 [결정 231](decisions.md#benchmark-sustainable-throughput)(서비스 SLO가 아닌 잠정 벤치마크 기준), 장애 주입 두 층은 [결정 229](decisions.md#benchmark-fault-injection), DLT 발행 실패 주입은 [결정 235](decisions.md#dlt-write-failure-injection), 결과 보관은 [결정 233](decisions.md#benchmark-result-storage), 층 2 벤치 위치는 [결정 234](decisions.md#benchmark-messaging-module)다. 여기서 다시 적지 않는다.

### 측정 대상과 두 층

| 층 | 무엇 | 대표 업무 | 주입 | 결과를 읽는 범위 |
|---|---|---|---|---|
| 층 1 E2E | `verify-jib.py --measure`가 띄우는 격리 스택(앱 12·MySQL·Kafka·Prometheus) | 구매 여정: 주문 → 모의 PG 결제 확정 → Order `OrderPaid`(Outbox → `stove.order.v1`) → License 구매 근거 생성(결정 208의 끝점). Settlement·Payment 소비도 같이 돈다 | 밖에서만: 소비 DB 권한 회수, `docker kill`, 잘못된 봉투 직접 발행, DLT `max.message.bytes` | 업무 완료 시간·업무 성공률·업무 중복·장애의 업무 영향. 이 통합 환경(4코어·23GB 공유)의 값 |
| 층 2 메시징 구간 | `benchmarks:messaging` 시험 앱(운영과 같은 `common:messaging-kafka`·`common:messaging` 자동 구성) + 별도 프로세스 부하 발생기 | 시험 리스너가 Inbox와 시험 표 한 행을 한 트랜잭션으로 쓴다(업무 대신 최소 DB 작업) | 헤더 `x-bench-fail: transient:N`·`permanent`, DLT `max.message.bytes`, 프로세스 kill | 전달 계층의 처리량·지연·재시도·격리·DLT. 업무 처리 성능으로 읽지 않는다 |

**환경으로 기록할 값(회차마다 `summary.json`)** — 브로커 1대 `apache/kafka:3.9.0`(KRaft), 토픽 파티션 3(층 2 파티션 16 계열은 따로), 복제 1, producer `acks=all`·`enable.idempotence=true`·`retries=3`·`linger.ms`·`batch.size`·압축(지정 없음이면 그 사실), 소비 `enable-auto-commit=false`·`ack-mode: record`·`auto-offset-reset=earliest`·리스너 동시성 3(결정 212)·`max.poll.records`, 재시도 정책(1·2·4초, 총 4회)·격리처(격리 표 또는 DLT), 직렬화 `StringSerializer`(JSON 봉투), MySQL 버전·Hikari `maximum-pool-size`(앱 기본 20)·격리 수준, 호스트 CPU·메모리·디스크·커널, JVM 버전·힙 설정, Git 커밋, 부하 조건, 실행 일시. 기존 설정을 바꾼 계열은 이름에 표시하고 기존 설정 결과와 섞지 않는다.

### 지표 정의

시각: 층 1은 같은 MySQL 서버의 DB 시각, 층 2는 같은 호스트의 벽시계(`System.currentTimeMillis`, 프로세스 사이라 단조 시계를 쓸 수 없다)다. 층 2 발행 확인 지연처럼 한 프로세스 안 구간은 단조 시계(`System.nanoTime`)로 잰다. 호스트 사이 시계 비교는 없다(모두 한 호스트). 지연 분포는 HdrHistogram(값 해상도 유효숫자 3자리, 1µs ~ 1시간)으로 모아 회차마다 원본 히스토그램을 보존하고 p50·p95·p99·평균·최대·표본 수를 낸다. 시계열은 10초 칸이다.

| 묶음 | 지표 | 단위 | 정의 | 수집 위치·방법 |
|---|---|---|---|---|
| 처리량 | 발행 요청률 | msg/s | 부하 발생기가 `send`를 부른 수 / 시간 | 층 2 발생기 계수기. 층 1은 Offered(주문 HTTP 요청 수 / 시간) |
| | 발행 확인률 | msg/s | 브로커 확인(`acks=all`) 콜백이 성공으로 끝난 수 / 시간 | 층 2 발생기. 층 1은 `outbox_event` `SENT` 전이(Outbox 지표) |
| | 수신률 | msg/s | 리스너가 레코드를 처음 받은 수 / 시간(재전달 제외) | 층 2 수신 시도 기록(아래). 층 1은 측정하지 않음(업무 코드 계측 금지) |
| | 처리 완료율 | msg/s | 업무(층 2는 시험 표) 커밋 수 / 시간 | 층 2 `completed_at`, 층 1 Completed = `product_license.received_at` |
| | 처리 실패율 | msg/s | 리스너 실패 횟수 / 시간 | `stove.kafka.consumer.failed-deliveries` |
| | 발행·소비 차이 | msg/s | 발행 확인률 − 처리 완료율(구간 평균과 10초 시계열) | 위 두 값 |
| 지연 | 발행 확인 | ms | 발행 요청 → 확인 콜백 | 층 2 발생기(단조 시계) |
| | 브로커 구간 | ms | 발행 확인 → 첫 수신 | 층 2 |
| | 처리 | ms | 첫 수신 → 처리 완료 | 층 2 |
| | 메시징 종단 | ms | 발행 요청 → 처리 완료(재시도 없는 메시지) — 층 2 판정 지연 | 층 2 |
| | 재시도 포함 완료 | ms | 발행 요청 → 최종 처리 완료(재시도한 메시지만) | 층 2 |
| | 업무 종단 | ms | 결제 확정(`purchase_order.result_occurred_at`) → 구매 근거 — 층 1 판정 지연 | 층 1 `journey_latency.py` |
| | 업무 종단(보조) | ms | 주문 생성 → 구매 근거 | 층 1 |
| Backlog | 소비 지연 | 건 | 그룹·파티션별 (끝 offset − 커밋 offset) | 기존 `ConsumerLagMetric` 게이지·`collect-lag.sh` |
| | Outstanding | 건 | 요청됐지만 최종 업무 상태가 아닌 주문 수 | 층 1 요청 기록과 DB 시각으로 10초마다 계산 |
| | Backlog 해소 시간 | s | 부하 종료 → 소비 지연 0·Outstanding 0 | 시계열 |
| 정합성 | 유실 | 건 | 발행 확인됐는데 제한시간 안에 최종 상태(완료·격리·DLT)가 없는 메시지 | 메시지 ID 대조(층 2), 주문번호 대조(층 1) |
| | 중복 전달 | 건 | 같은 메시지 ID를 두 번 이상 받음 | 층 2 수신 기록, 층 1 Inbox 차단 수 |
| | 중복 반영 | 건 | 업무(시험 표·구매 근거)가 같은 ID로 두 번 이상 생김 | DB 대조 |
| 재시도·실패 | 재시도 횟수 | 회 | 메시지별 시도 수 − 1 | 층 2 수신 시도 기록. `failed-deliveries`는 실패 횟수이지 재시도 횟수가 아니다. 층 1은 메시지별 시도 기록이 없어 합계를 **추정**만 한다: 측정 구간의 모든 실패 메시지가 성공 또는 격리로 확정되고 `recovery-failures` = 0일 때 `failed-deliveries` − `recovered`(실패 뒤 성공한 메시지는 실패 수 = 재시도 수, 격리된 메시지는 실패 수 = 재시도 수 + 1). 그렇지 않으면(재시도 진행 중, `retryUntilSuccess`로 계속 도는 중, 격리 기록 실패로 재전달) "산출 불가"로 적는다 |
| | 재시도 성공률 | % | 재시도한 메시지 중 격리 없이 완료된 비율 | 층 2 |
| | 최종 실패 | 건 | 격리 표·DLT로 간 메시지 | `stove.kafka.consumer.recovered`, 격리 표 행, `stove.kafka.dead-lettered` |
| | 격리처 기록 실패 | 회 | 격리 표 기록·DLT 발행 실패 | `stove.kafka.consumer.recovery-failures` |
| | 예외 유형별 | 회 | 원인 예외 클래스별 실패 횟수 | `failed-deliveries`의 `exception` 태그 |
| 자원 | CPU·메모리 | %·MiB | 컨테이너별(앱·Kafka·MySQL) 평균·최대, 처리 완료 1건당 CPU초 | `resource_sampling`(2초 `docker stats`) |
| | JVM | MiB·회·ms | 힙 사용·GC 횟수·정지 합과 비율 | Actuator `jvm_memory_used_bytes`·`jvm_gc_pause_seconds` |
| | 디스크·네트워크 | MB·MB/s | 데이터 경로 증가, 블록 I/O, 네트워크 I/O | `docker stats`·`du` |
| | DB | 건·ms | Hikari 대기 연결·획득 시간, 잠금 대기, 초당 조회 | Hikari 지표·`performance_schema` |
| 복구 | 재시작 시간 | s | kill → 컨테이너 healthy | 하네스 |
| | 처리 재개 시간 | s | healthy → 첫 처리 완료 | 시계열 |
| | 장애 전후 변화 | msg/s·ms | 장애 전 5분과 회복 뒤 5분의 처리량·p95·p99 | 시계열·히스토그램 |

**층 2 수신 시도 기록** — 실패한 처리는 시험 표·Inbox 기록까지 롤백되므로 DB 행으로는 최초 수신과 재전달·재시도를 가를 수 없다. 시험 리스너는 시도마다 (메시지 ID, 시도 번호, 파티션·offset, 받은 시각, 결과: 성공·실패·격리)를 업무 트랜잭션 **밖**의 프로세스 메모리에 쌓고, 별도 스레드가 1초마다 회차 폴더의 파일에 덧붙인다(처리 경로에서 동기 DB 쓰기를 하지 않음). 수신률·재시도 횟수·중복 전달·처리 지연은 이 기록에서 계산한다. 프로세스를 죽이는 시나리오(5·6)에서는 죽기 전 마지막 1초 안의 시도 기록이 사라질 수 있고, 그 구간에서 실패해 롤백된 시도는 DB에도 흔적이 없어 **복원할 수 없다**. 그래서 그 회차의 수신·재시도·중복 전달 수는 하한값으로 표시하고, 빠질 수 있는 구간(kill 시각 전 1초)을 함께 적는다. 같은 기록으로 계산하는 브로커 구간·처리 지연 분포도 그 구간의 표본이 빠져 치우칠 수 있으므로, 그 회차의 지연 통계에 "kill 직전 표본 누락 가능"을 표시하고 kill 없는 회차의 분포와 바로 비교하지 않는다. 메시징 종단 지연도 "재시도 없는 메시지"를 이 기록으로 가르므로, kill 직전 실패한 시도가 빠진 메시지가 재시도 없는 쪽으로 잘못 들어갈 수 있다. 그래서 kill 회차는 재시도 여부로 나누지 않은 전체 메시지의 발행 요청 → 처리 완료 분포(발행 기록과 시험 표 커밋 시각으로 계산)를 함께 적고, 재시도 여부로 나눈 분포에는 "분류 오차 가능"을 표시한다. 층 1 업무 종단 지연은 DB 시각만 써서 영향을 받지 않는다. 유실·중복 반영 판정은 이 기록이 아니라 발행 기록과 시험 표·Inbox의 최종 상태로 하므로 영향을 받지 않는다.

발행 요청 수를 처리 완료 처리량으로 쓰지 않는다. 소비 지연 0은 처리 완료를 뜻하지 않으므로(offset 커밋과 업무 커밋은 다른 기록) 둘을 따로 적는다.

<a id="kafka-baseline-layer2"></a>
**층 2 실행** — `benchmarks:messaging` 모듈(결정 234)의 세 프로그램을 `tools/measurement/bench_messaging.py`가 서로 다른 프로세스로 띄운다. 회차마다 MySQL·Kafka 컨테이너를 새로 띄워 앞 회차의 메시지·offset·Inbox가 섞이지 않게 한다(결정 230). 다른 컨테이너 대조는 실행 전후 `measure_guard.py`로 한다.

| 프로그램 | 하는 일 | 남기는 원본(회차 폴더 `runs/E13/<회차>/`) |
|---|---|---|
| 시험 앱 `app.BenchApplication` | 운영과 같은 자동 구성·Kafka 설정에서 Inbox + 시험 표 `bench_message` 한 행을 한 트랜잭션(READ COMMITTED)으로 쓴다. `x-bench-fail`이면 두 기록을 DB에 보낸 뒤 던져 실제 롤백을 거친다. 프로필 `dlt`는 격리 표 자동 구성을 빼서 DLT로 보낸다(Inbox는 그대로) | `attempts-<프로세스>.csv`(수신 시도), DB의 시험 표·격리 표, `app.log` |
| 부하 발생기 `load.LoadGenerator` | open-loop: n번째 메시지의 예정 시각을 `시작 + n/발행률`로 미리 정하고 늦어도 뒤 일정을 밀지 않는다. 같은 씨앗이면 같은 키·실패 배치. 실패는 측정 구간에만 | `published.csv`(예정·요청 시각, 확인 지연, 파티션·offset), `generator.json`(목표·달성 발행률, 예정 대비 지연) |
| 요약기 `report.RunReport` | 위 원본과 스크립트가 내보낸 `bench_message.tsv`·`quarantine.tsv`·`dlt.csv`·`run.json`(환경·조건·소비 지연·자원·지표 차이)으로 `summary.json`을 만든다. 판정(결정 231)은 하지 않는다 | `summary.json`(원본 파일 SHA-256 포함), `bench_graphs.py`가 그린 `throughput.svg`·`latency.svg`·`lag.svg` |

구현에서 정한 계산 규칙(지표 정의의 빈칸):
- 처리 완료 시각은 둘이다. 수신 시도 기록의 `APPLIED` 종료 시각(커밋 뒤)으로 처리·메시징 종단 지연을 내고, 시험 표 `completed_at_us`(커밋 직전)로 재시도 구분 없는 `e2e_all`과 처리 완료율을 낸다.
- 브로커 구간이 음수인 표본(확인 콜백보다 수신이 먼저)은 분포에 넣지 않고 `negative`로 센다.
- 중복 전달 = `APPLIED` 뒤에 같은 메시지를 다시 받은 시도(Inbox가 거른 `DUPLICATE` 포함). 재시도(`FAILED` 뒤 다시 받음)와 나눈다.
- 측정 창은 발생기가 예정 시각으로 고정한 반열린 구간 `[측정 첫 메시지의 예정 시각, + 측정 시간)`이다. 발행·확인·수신·처리 완료율은 이 창 안의 사건 수 / 측정 시간이고, 발생기 달성률은 창 안에 실제로 보낸 측정 메시지 수 / 측정 시간이다 — 일정이 밀려 창 밖으로 나간 메시지는 미달로 드러난다. 수신률은 메시지별 첫 수신만 센다.
- 확인 시각 = 발행 요청 시각 + 확인 지연(같은 순간을 기준으로 단조 시계로 잰 값).
- 재시도 횟수 = 첫 반영(또는 Inbox가 거른 재전달)까지의 시도 수 − 1. 4번 모두 실패해 격리된 메시지는 3회다. 재시도 성공률의 분모는 두 번째 시도가 있었던 메시지다.
- 최종 상태: 시험 표 행 = 완료, 격리 표 `KEY_STOPPED` 행만 있음 = 키 정지 보관, 그 밖의 격리 표 행·DLT = 최종 실패. 셋 다 없으면 유실이다.
- 같은 키 순서: 키마다 시험 표 행을 자동 증가 id 순으로 놓고 발행 offset이 줄어든 곳을 센다. id는 INSERT 때 붙으므로 일반적으로는 커밋 순서가 아니지만, 같은 키는 같은 파티션 → 한 소비자 스레드가 앞 레코드의 트랜잭션을 커밋한 뒤에야 다음 레코드를 처리하므로(`ack-mode: record`, 비동기 처리 금지 ArchUnit) 같은 키 안에서는 id 순서 = 커밋 순서다. 리밸런스로 파티션이 옮겨 가는 순간 두 소비자가 겹치면 이 전제가 깨질 수 있어, kill·리밸런스 회차의 순서 위반 0은 이 한계와 함께 적는다.
- 시도 번호는 레코드(파티션·offset)별로 프로세스 안에서 센다. 시험 앱을 다시 띄우면 1부터라, kill 회차의 재시도 횟수는 위 하한값 규칙을 따른다.
- 수신 시도 기록 쓰기가 실패하면 시험 앱은 그 묶음을 다음 내보내기에서 다시 쓴다. 요약기는 끊긴 줄(줄 끝 표시 칸 `#`가 없는 줄)을 버리고 같은 줄은 하나만 쓰며, 완료됐는데 시도 기록이 없는 메시지 수와 버린 줄 수를 `counts`에 낸다. kill 없는 회차에서 이 값이 0이 아니면 그 회차는 무효로 보고 다시 잰다.
- 최종 상태 대기는 부하 종료(발생기가 마지막 확인을 받은 순간, `generator.json`의 `finished_us`) 뒤 최대 10분(결정 231)이고, 넘으면 `run.json`의 `timed_out`이 참이다.

`smoke`는 저부하(20 msg/s, 예열 5초·측정 30초, 일시 실패 5%·영구 실패 1%)를 격리 표·DLT 두 계열로 돌려 계측이 맞물리는지만 본다(유실·중복 반영·순서 위반 0, 주입한 영구 실패 = 최종 실패, 재시도 뒤 완료 있음, 시도 기록 누락·손상 0). 성능 수치로 쓰지 않는다.

<a id="kafka-baseline-layer1"></a>
**층 1 실행** — `tools/measurement/e2e_baseline.py stages`가 주문률마다 `verify-jib.py --measure`를 한 번씩 부른다. 한 회차 = 새 격리 스택(앱 12·MySQL·Kafka 등) 하나라 앞 회차의 메시지·offset·Inbox·업무 데이터가 섞이지 않는다(결정 230). 회차마다 `measure_guard.py`로 감싸고(위반이면 그 자리에서 멈춘다), 진행 상태를 `runs/E13/<계열>/state.json`에 남겨 끊기면 끝난 회차를 건너뛴다. 같은 계열을 다른 측정 시간·예열·구매자·장애 조건으로 이어 돌리면 거절한다. 판정(결정 231)은 하지 않는다.

| 부분 | 하는 일 | 남기는 것(verify-jib 회차 폴더) |
|---|---|---|
| 부하 드라이버 `:e2e:messagingLoadTest` | 주문마다 예정 시각을 `시작 + n × 주기`로 미리 정하는 open-loop. 예정·요청·응답 시각을 epoch µs로, 부하 종료(관찰 기한의 기준)로 마지막 요청 시각을 남기고, 예정 시각으로 고정한 측정 창 `[측정 첫 예정 시각, + 측정 시간)`에 실제로 보낸 측정 주문 수로 달성률을 낸다. 환불이 없으면 끝 상태를 HTTP로 묻지 않는다(해소 구간에 조회 부하를 더하지 않게) | `load.json`(`measuredWindow` 포함), 첫 주문 시각 표시 `load.json.started` |
| `journey_timeseries.py` | 요청마다 시작(드라이버 요청 시각)과 끝(구매 근거 `received_at`·결제 실패 `updated_at`·HTTP 거절 응답 시각)을 한 시간축에 놓고 Offered·Completed·실패·거절·Outstanding 10초 시계열, 창 안 완료와 그 뒤 최종 완료, 업무 해소(마지막 요청 → 마지막 끝)를 낸다. 미해소가 남으면 부하 종료(마지막 요청) 뒤 10분까지 기다린다(결정 231). 끝이 시작보다 앞선 주문이 있으면 시각을 한 축에 놓을 수 없어 회차를 무효로 본다 | `timeseries.json` |
| 소비 지연 표본 | 10초마다 브로커에 `kafka-consumer-groups --describe --all-groups`로 묻는다(앱의 `records.lag`는 멈춘 동안 0을 보고한다, D-026). 커밋 없는 파티션은 합에서 빼고 따로 센다(로그 끝도 0이면 쌓인 것이 없으므로 지연 0으로 안다). Backlog 해소 시간(지표 정의: 부하 종료 → Outstanding 0·소비 지연 0)은 업무가 다 끝난 뒤 지연 0을 **안** 첫 표본(그룹이 있고 합 0, 모르는 파티션 0) 시각이라, 업무가 끝나도 지연 0 표본이 올 때까지(기한 안) 더 잰다(표본 간격 10초가 해상도). 표본 자체가 Kafka 컨테이너에 CLI 기동 부하를 더한다 — 모든 회차에 같으므로 조건으로 적는다 | `timeseries.json`의 `lag` |
| 장애 주입 `--fault`(`support/e2e_faults.py`) | 아래 네 가지. 시각은 첫 주문 예정 시각부터의 초다(Gradle 기동·상품 출시가 섞이지 않게) | `result.json`의 `faults`(사건 시각·사실·문제) |
| `e2e_graphs.py` | 위 시계열로 Offered·Completed, Outstanding, 소비 지연 SVG | `e2e-*.svg` |

장애 주입(결정 229 층 1·결정 235):
- `db-revoke` — 소비 모듈 업무 표 하나의 `INSERT` 권한을 정한 시간 동안 회수했다 되돌린다(재시도 창 약 7초보다 짧으면 시나리오 3, 길면 4). MySQL은 스키마 단위 권한 변경을 열린 연결에 바로 적용하지 않으므로(다음 `USE`부터), 부하 전에 그 스키마 권한을 같은 내용의 표 단위 권한으로 바꾸고 그 스키마 연결을 한 번 끊어 풀이 다시 열게 한다(끊기지 않은 연결이 남으면 무효). 측정 구간 전이라 결과에 섞이지 않는다. 회차가 끝나면 원래 스키마 단위 권한으로 되돌리고, `SHOW GRANTS`로 읽은 표 단위 권한을 하나씩 지운 뒤 다시 읽어 남은 것이 없을 때만 복원으로 친다(MySQL "그런 권한 없음" 1147만 이미 없는 것으로 보고, 연결·시간 초과 오류는 복원 실패). 효과는 그 앱 `failed-deliveries`가 회수 동안 늘었는지로 확인한다(읽지 못하거나 0이면 무효).
- `kill` — 컨테이너를 `docker compose kill`하고 정한 시간 뒤 `start`(시나리오 5·6).
- `malformed` — 계약 헤더 없는 레코드를 업무 주문과 겹치지 않는 키로 직접 발행한다. 발행한 키마다, 그 토픽을 구독하는 소비 그룹(브로커에서 읽음)마다 격리 표에 행이 생겼는지 대조한다.
- `dlt-limit` — Store DLT(`stove.catalog.v1.DLT`)를 원본과 같은 파티션 수로 미리 만들고 그 토픽에만 `max.message.bytes`를 낮춘 뒤, 같은 키의 잘못된 봉투 2건을 `stove.catalog.v1`에 넣는다. 장애 중 Store `recovery-failures`가 늘고 DLT 지표·DLT 토픽에 아무것도 없어야 하며, 두 건이 들어간 원본 파티션(키로 Kafka 기본 파티셔너 `murmur2`를 계산)을 발행 전 로그 끝부터 읽어 그 키 두 건의 실제 offset을 찾는다(그 사이 다른 레코드가 끼어들 수 있어 발행 전 로그 끝을 첫 건으로 쓰지 않는다. 읽는 시간만큼 장애가 길어지지 않게 설정 복원 뒤에 읽는다). 장애 중 표본에서 그 파티션의 Store 커밋 offset이 첫 건을 넘지 않고(그 파티션 행이 표본에 없으면 확인하지 못한 것으로 무효) 다른 파티션은 밀리지 않아야 한다. 설정을 되돌린(원래 명시 설정이 없으면 지운) 뒤에는 원본 커밋 offset이 두 번째 건을 지나고, 그 뒤 15초 더 지켜봐도 두 건이 발행 순서대로 한 번씩만 저장돼 있어야 한다. 제한값이 실제 DLT 배치 크기(`kafka-dump-log`)보다 작았는지도 확인한다. 설정 복원은 정상·오류 종료 모두에서 시도한다.

부하가 실패하거나 관찰 기한을 넘기면 아직 걸지 않은 장애는 걸지 않고, 진행 중인 장애를 깨워 되돌린다(권한·DLT 설정 복원, 내린 컨테이너 재시작). 장애 명령 하나는 120초 안에 끝나게 묶고, 정리는 그보다 길게 기다려 진행 중인 명령이 끝난 뒤 되돌린다. 장애마다 거는 단계와 되돌리는 단계는 같은 잠금 안에서 돌아, 시한 안에 끝나지 않은 장애 스레드가 있어도 정리의 복원과 함께 돌지 않는다. 정리는 장애마다 그 잠금을 시한 안에서만 기다리고, 못 얻으면 그 장애를 미확인으로 두고 다른 장애의 복원을 계속한다. 그런 스레드가 남거나 되돌리지 못한 장애가 있으면 회차는 무효이고(`restore_unconfirmed`), 실행기는 종료 코드 3으로 멈춰 다음 회차를 돌리지 않는다.

장애 회차의 유효성은 "장애가 계획대로 일어나고 되돌려졌는가"다(브로커 재시작 `--restart-broker-at`의 주입 실패 포함). 업무 미완료·소비 누락 같은 정상 회차의 무효 사유는 장애 회차에서는 측정 결과라 `validity.outcome`으로 옮긴다. 계측 무효 사유(예정보다 늦은 출발, 발생기 달성률 미달, 드라이버·DB 시각 역전)는 장애 회차에서도 무효다. 정상 회차는 기존 조건에 발생기 달성률 99% 미만을 무효 사유로 더했다(결정 231).

`smoke`는 2주문/s·측정 120초의 정상 회차 하나와, 같은 부하에 네 장애를 겹치지 않게 넣은 회차 하나를 돈다(정상 회차 유효·미해소 0, 장애 회차는 네 장애 모두 문제 없음). 성능 수치로 쓰지 않는다.

### 시나리오와 각 층의 실행

| 시나리오 | 층 1 | 층 2 | 판정 |
|---|---|---|---|
| 1 정상 | 결정 231의 E2E 기준선 | 결정 231의 메시징 기준선, 결정 230의 기준 조건 | 결정 231 기준선 |
| 2 부하 증가·포화 | 결정 230의 층 1 주문률 단계로 탐색, 경계 정식 | 결정 230의 층 2 변수(크기·발행률·동시성, 파티션 3·16 계열)를 하나씩. 키 분포·파티션별 편차 기록 | 결정 231 최대 지속 처리량 |
| 3 일시 실패·재시도 | 소비 DB 업무 표 INSERT 권한을 재시도 창(약 7초)보다 짧게 회수 | `transient:N`(N=1·2·3) 1% | 재시도 횟수·지연, 처리량 감소, 정상 메시지 간섭 |
| 4 영구 실패·격리·DLT | 권한을 길게 회수 → 격리 → `quarantine/replay`. 잘못된 봉투 발행. DLT 발행 실패(store `stove.catalog.v1.DLT`) | `permanent` 0.1%(격리 표 경로·DLT 경로), DLT `max.message.bytes`(결정 235) | 최종 실패 판정까지 시간, 격리·DLT 성공률, 기록 실패 시 원본 보존, 정상 처리 영향 |
| 5 소비자 장애·복구 | 부하 중 `docker kill license` → 정한 시간 뒤 시작 | 시험 앱 프로세스 kill → 재시작 | 쌓인 지연, 재개 시간, 해소 시간, 회복 처리량·지연, 유실·중복 |
| 6 처리 중 장애 | 처리 중 반복 kill(업무 커밋 뒤 offset 커밋 전 구간을 확률적으로 맞춤), Inbox 표 권한 회수로 업무 롤백 | 같음 | 업무 일관성, Inbox 차단, 중복 반영 0 |

Kafka 트랜잭션은 쓰지 않는다(원자성은 Outbox, `acks=all`, `ack-mode: record`). "Kafka 트랜잭션 롤백"은 해당 없음이다. Kafka와 업무 DB 사이 원자성은 없고, 실패할 수 있는 지점은 (가) 업무 커밋 뒤 Outbox 발행 전 — 릴레이가 다시 보낸다, (나) 발행 확인 전 브로커 기록 — 재발행으로 중복 가능, Inbox가 거른다, (다) 소비 업무 커밋 뒤 offset 커밋 전 — 재전달, Inbox가 거른다, (라) DLT 저장 뒤 offset 커밋 전 — DLT 중복 가능(별도 시나리오)이다.

### 벤치마크 계약 — 다른 기술의 독립 구현이 지킬 것

> 이 계약으로 다른 기술을 재는 비교는 하지 않기로 했다([결정 close-messaging-comparison](decisions.md#close-messaging-comparison)). 아래는 Kafka 기준선을 잴 때 정한 조건의 기록이다.

구현 인터페이스가 아니다. RabbitMQ·PostgreSQL 큐 등으로 같은 업무를 따로 만들어 Kafka 기준선과 같은 판정으로 비교할 때의 조건이다. 앱 내부에 공통 추상화를 다시 두지 않는다(결정 227).

1. **페이로드** — 층 2: UTF-8 JSON 본문, 크기 1·10·100KB(패딩 필드로 맞춤), 헤더 `eventId`(UUID, 메시지 ID — 운영 봉투의 `EventHeaders.EVENT_ID`)·`eventType`(`BenchMessage`)·`x-bench-sent-at`(발행 요청 시각, epoch µs)·`x-bench-fail`(선택). 키는 정한 개수의 키를 고르게 돌려 쓴다(기본 600개, 회차 설정에 기록). 층 1: 현행 `OrderPaid` 봉투 그대로.
2. **업무와 기대 상태** — 층 2: 메시지마다 시험 표에 한 행, 같은 ID 두 행 없음. 층 1: 결제 확정된 주문마다 구매 근거 한 행, 정산 매출 한 행.
3. **전달 보장** — 최소 1회 전달, 같은 키는 발행 순서대로 한 번에 하나 처리, 소비 그룹 팬아웃(그룹마다 모든 메시지), 중복 전달은 소비자 멱등(Inbox에 해당하는 것)이 막아 업무 중복 반영 0.
4. **재시도·최종 실패** — 일시 실패는 그 자리에서 1·2·4초 간격으로 재시도(총 4회)하고 그동안 같은 키의 뒤 메시지는 처리하지 않는다. 다 실패하면 그 메시지를 보관하고 같은 키의 뒤 메시지도 보관 뒤에 쌓아, 운영자가 키 단위로 원래 순서대로 다시 넣을 수 있어야 한다. 보관 기록이 실패하면 메시지를 처리된 것으로 넘기지 않는다.
5. **장애 주입** — 위 시나리오 표의 방법과 같은 효과(소비 저장소 쓰기 거부, 소비 프로세스 강제 종료, 격리처 쓰기 거부)를 그 기술에서 만든다. 방법이 다르면 결과에 적는다.
6. **부하·지표·판정** — 결정 230의 조건, 위 지표 정의, 결정 231의 판정식을 그대로 쓴다. 기술마다 자기 저부하 p99로 2배 기준을 적용한 결과는 "상대적 성능 저하" 비교이고, 기술 사이 절대 비교는 같은 부하의 실제 p95·p99·완료 처리량으로 따로 한다.
7. **기술 고유 기능** — offset 되감기·파티션 배정·소비자 그룹 리밸런스처럼 Kafka 고유인 것은 필수 조건으로 두지 않는다. 업무가 꼭 필요로 하면(예: 과거 이벤트 재처리) 별도 평가 항목으로 적는다.
8. **통과 기준** — 정상 시나리오에서 유실 0·업무 중복 반영 0·같은 키 순서 위반 0, 그리고 결정 231의 복구 관찰 제한시간 안 최종 완료. 하나라도 어기면 그 구현의 성능 수치는 비교에 쓰지 않는다.

<a id="kafka-baseline-results"></a>
### 결과 (작업 B4, 2026-11-27~28)

환경: OCI Ampere A1 4코어·23GB 호스트 하나, 층 1은 앱 12개·MySQL·Kafka(브로커 1)·부하 드라이버를 함께 띄운 통합 환경이다. 아래 최대 지속 처리량은 이 환경의 결과이고 Kafka 자체 성능으로 일반화하지 않는다(결정 230). 판정은 결정 231의 잠정 벤치마크 기준(SLO 아님)이다. 회차마다 `measure_guard` 전후가 같았다(모든 회차). 회차 요약·그래프는 [`experiments.d/E13/`](experiments.d/E13/)의 회차 이름 폴더, 메시지별 원본·로그는 실행 호스트 `esd-run-archive/E13/<회차>/`(`SHA256SUMS` 포함)에 있다(결정 233).

**기준선(정식: 예열 5분 + 측정 15분, 3회)**

| 층 | 회차 | p50 | p95 | p99 | 표본 | 기준선 p99(3회 중앙값) | 지연 조건(×2) |
|---|---|---|---|---|---|---|---|
| 층 1(결제 확정 → 구매 근거), 2주문/s | `l1-base-r1~r3` | 168.8·179.5·179.7ms | 272.4·269.5·272.0ms | 302.0·305.2·301.0ms | 회차당 1,800 | **302.04ms**(범위 301.0~305.2) | 604.1ms(1.5배 453.1, 3배 906.1) |
| 층 2(발행 요청 → 처리 완료, 재시도 없음), 1KB·100 msg/s·동시성 3·파티션 3 | `l2-base-r1b~r3b` | 9.39·9.25·9.18ms | 14.47·14.05·14.13ms | 20.13·20.08·20.64ms | 회차당 90,000 | **20.13ms**(범위 20.08~20.64) | 40.25ms(1.5배 30.19, 3배 60.38) |

두 층 모두 달성률 100%, 미해소·유실·중복·순서 위반 0. 층 2 처리 지연(첫 수신 → 커밋 뒤) p50 약 7.2ms가 `e2e_all`(커밋 직전) p50 약 3.7ms보다 큰 것은 두 완료 시각의 정의 차이다(위 층 2 수신 시도 기록). 층 2 브로커 구간은 표본의 약 0.3%가 음수(수신 기록이 발행 확인 기록보다 앞섬)라 쓰지 않는다.

**최대 지속 처리량(결정 231)**

| 층 | 통과 단계 | 실패 단계 | 결과 |
|---|---|---|---|
| 층 1 | 6주문/s — 정식 3회 p99 506.2·495.6·478.7ms, 완료/유입 99.96~100.04% | 7주문/s — 정식 p99 623.6ms(8주문/s 629.5ms) | **[6, 7)주문/s** |
| 층 2(기준 구성) | 100 msg/s — 기준선 정식 3회 | 110 msg/s — 정식 p99 51.0·42.4·37.4ms(3회 중 2회 실패), 완료/발행 100% | **[100, 110) msg/s** |

- 두 층 모두 처리량은 경계 위에서도 따라갔고, 걸린 조건은 지연 하나다. 층 1의 처리량 포화(완료/유입 < 99%)는 15주문/s(62%)부터, 층 2는 약 250 msg/s(동시성 3)부터다.
- 탐색(짧은 회차)의 p99는 정식보다 흔들린다: 층 1 5주문/s 탐색(예열 1분) 672ms → 정식 약 445ms, 7주문/s 탐색(측정 5분) 539ms → 정식 623.6ms. 그래서 경계는 정식으로만 정했다(결정 230).
- 층 1 정식 5주문/s 4회(440.3~449.3ms)와 4주문/s 1회(411.2ms)도 통과했다.
- 층 1 탐색 40주문/s는 HTTP 실패 5,425건으로 무효다.

**층 1 탐색**(1차 예열 1분·측정 3분, 2차 같음, 3차 예열 5분·측정 5분)

| 주문률 | 3 | 4 | 5 | 6 | 7 | 8 | 10 | 15 | 20 | 40 |
|---|---|---|---|---|---|---|---|---|---|---|
| p99 | 413ms | 565ms | 672ms | 507ms | 539ms | 631ms | 5.07초 | 2.12초 | 16.0초 | 무효 |
| 완료/유입 | 100.4% | 99.9% | 100.2% | 100.1% | 99.8% | 99.9% | 101.2% | 61.9% | 38.1% | 0.9% |

**층 2 기준 발행률과 변수 비교**([결정 236](decisions.md#layer2-base-rate))

결정 230의 기준 1,000 msg/s에서 소비가 포화돼(동시성 3 약 250/s, 동시성 1 약 110/s, 1,000~10,000 msg/s 모두 완료 170~216/s, 100KB는 9.3/s) 한 변수씩 비교할 수 없었다. 메시지마다 DB 트랜잭션(Inbox·시험 표·커밋)을 여는 소비 방식의 한계이고 CPU는 남았다(앱 50%·MySQL 68%). 포화점 탐색(예열 2분·측정 3분): 110·120·130·150·200 msg/s는 완료 100%이나 p99 179.7·134.5·345.1·74.8·254.7ms, 250은 99.0%·p99 45.2초, 300은 85%. 기준 발행률은 정식 검증된 100 msg/s로 고정했다.

| 구성(100 msg/s, 탐색: 예열 2분·측정 3분, 1회) | p50 | p95 | p99 | 완료/발행 | 미처리(창 시작 → 창 끝, 창 안 10초 칸 끝의 최대) | 관찰 |
|---|---|---|---|---|---|---|
| 기준(정식) | 9.4ms | 14.5ms | 20.1ms | 100% | 0 → 0, 최대 1 | 기준선 |
| 크기 10KB | 9.0ms | 13.6ms | 26.6ms | 100% | 0 → 0, 최대 0 | 완료·미처리는 기준과 같고 p99가 조금 높다 |
| 크기 100KB | 9.5ms | 761ms | 1.59초 | 100% | 0 → 0, 최대 162 | 처리량은 따라가나 창 안에서 일시적으로 밀리고 꼬리 지연이 크게 는다 |
| 동시성 1 | 30.9ms | 6.2초 | 7.7초 | 104% | 740 → 2, 최대 638 | 예열 동안 밀린 740건을 창 안에서 따라잡음. 포화 근처(한계 약 110/s의 약 91%) — 수용 능력 결과로만 쓴다 |
| 동시성 2 | 9.0ms | 14.8ms | 26.9ms | 100% | 0 → 0, 최대 0 | 완료·미처리는 기준과 같고 p99가 조금 높다 |
| 파티션 16·동시성 3 | 8.9ms | 13.4ms | 19.8ms | 100% | 1 → 0, 최대 0 | 기준과 비슷하다 |
| 파티션 16·동시성 16 | 9.0ms | 13.0ms | 18.7ms | 100% | 0 → 1, 최대 1 | 기준과 비슷하다 |

미처리 = 10초 칸 누적 발행 − 누적 완료. "창 안 최대"는 창 안 각 10초 칸 끝의 최대이고 창 시작 값은 들어가지 않는다(창 시작을 포함한 최대는 동시성 1이 740, 파티션 16·동시성 3이 1). 변수 회차는 각 1회 탐색이라 정상 상태(재현성 포함)를 확정하지 않는다. 정상 상태 조건(완료=유입·밀림 없음·지연 조건 안·재현성)은 기준 구성에서만 확인했다. 바꾼 구성이 포화 근처·지연 위반이면 그 구성의 부하 수용 능력 결과이고, 그 지연을 변수 자체의 독립적인 지연 효과로 해석하지 않는다(직접 처리 지연과 큐잉 지연을 나눌 수 없다, 결정 236). 변수 회차는 탐색 조건(측정 3분)이라 정식 기준선과의 차이에 회차 길이 차이도 섞인다. 파티션 16은 같은 동시성 3에서 기준과 차이가 없었다.

**장애 — 층 1**(2주문/s, 예열 1분·측정 10분, 장애는 첫 주문 뒤 180초. 장애마다 한 회차. 모두 장애가 계획대로 걸리고 되돌려졌다)

| 시나리오 | 장애 | p99 | 최대 | 미해소 | Backlog 해소 | 결과 |
|---|---|---|---|---|---|---|
| 3 일시 실패 | license 업무 표 `INSERT` 권한 3초 회수 | 366ms | 3.26초 | 0 | 2.5초 | 재시도(1·2·4초)로 회복 |
| 4 영구 실패 | 같은 권한 30초 회수(재시도 창 초과) | 20.1초 | 27.0초 | 10 | — | 10건 격리. `quarantine/replay` 재투입은 재지 않아 해소 시간 없음 |
| 4 잘못된 봉투 | 계약 헤더 없는 레코드 1건 | 356ms | 501ms | 0 | 1.5초 | 구독 그룹마다 격리, 업무 주문 영향 없음 |
| 4 DLT 발행 실패(결정 235) | Store DLT `max.message.bytes` 512B 30초 | 353ms | 476ms | 0 | 6.6초 | 장애 중 원본 보존, 복구 뒤 두 건 한 번씩 |
| 5 소비자 장애 | `docker kill license` 30초 뒤 시작 | 45.6초 | 49.9초 | 0 | 6.5초 | 재기동(앱 기동 약 40초 포함) 뒤 전부 완료 |
| 6 처리 중 장애 | license kill 5초 × 3(2분 간격) | 44.1초 | 45.8초 | 0 | 5.1초 | 전부 완료, 업무 중복 없음 |
| 6 처리 중 장애 | license Inbox 표 권한 3초 회수 | 360ms | 3.26초 | 0 | 1.3초 | 업무가 Inbox와 함께 롤백된 뒤 재시도로 회복 |

kill 회차의 지연은 대부분 컨테이너 재기동 시간이다(5초 kill도 최대 45초). 권한 30초 회차의 "다른 소비 그룹 1,200건(기대 1,190)"은 측정 검사의 한계다 — 검사가 구매 근거 완료 수를 모든 구매 흐름 그룹의 기대값으로 쓰는데, 라이선스 앞 단계 그룹(결제 요청·결제 결과·정산)은 결제된 1,200건을 모두 소비하는 것이 맞다.

**장애 — 층 2**(100 msg/s, 예열 2분·측정 10분)

| 시나리오 | 주입 | 완료율 | 재시도 없는 메시지 p99 | 결과 |
|---|---|---|---|---|
| 3 | `transient:1` 1% | 99.9/s | 4.10초 | 재시도 성공 100% |
| 3 | `transient:2` 1% | 71.7/s | 약 6분 | 유입을 못 따라감(포화) |
| 3 | `transient:3` 1% | 36.7/s | 13분 초과 | 관찰 기한 초과, 미처리 16,721건 |
| 4 | `permanent` 0.1%, 격리 표 | 95.5/s | 13.2초 | 53건 격리, 같은 키 뒤 메시지 2,554건이 키 정지로 대기 |
| 4 | `permanent` 0.1%, DLT | 99.8/s | 13.0초 | 54건 DLT 저장 |

- 관찰 기한 안에 끝난 네 회차(`transient:1·2`, `permanent` 두 경로)는 유실·중복 반영·순서 위반 0. 기한을 넘긴 `transient:3`은 중복 반영·순서 위반 0이고, 기한까지 처리되지 않은 16,721건(요약 `lost`)은 기한 뒤 다시 확인하지 않아 최종 유실 여부를 확인하지 못했다.
- 재시도 대기(1·2·4초, 리스너 스레드에서 기다림)가 그 파티션의 뒤 메시지를 함께 막는다. 1% 메시지가 한 번만 실패해도 정상 메시지 p99가 20ms → 4.1초가 되고, 두 번 이상 실패하면 대기 시간이 처리 능력을 잡아먹어 100 msg/s도 못 따라간다.
- 격리 표 경로의 대기 2,554건은 키 정지(같은 키 순서 보존)의 결과다. DLT 경로는 키를 멈추지 않아 완료율이 기준에 가깝다.
- 층 2 요약의 `lost`는 관찰 기한까지 처리되지 않은 메시지를 센다. 기한 안에 끝난 회차에서는 유실이고, 기한을 넘긴 회차(`timed_out: true` — `transient:3`, 1,000 msg/s 이상 1차 탐색)에서는 미처리와 유실을 가르지 못한다.

### 측정하지 못하는 것

- 브로커 여러 대·복제 장애·리더 전환: 로컬 브로커 1대라 만들 수 없다. 실행 방법만 남긴다.
- 호스트 사이 시계 오차: 모두 한 호스트라 해당 없음.
- 운영 실측 부하 특성: 운영이 없어 결정 230의 가정(초당 2주문 기준)을 쓴다.
- 층 2 프로세스 kill(시나리오 5·6): `bench_messaging.py`에 시험 앱을 죽였다 다시 띄우는 단계가 없다. 층 1 kill 결과로 대신한다.
- 격리 뒤 `quarantine/replay` 재투입 시간: 관리자 인증이 필요한 ops API를 회차 절차에 넣지 않았다.
- DLT 저장 직후 원본 offset 커밋 실패로 생기는 DLT 중복(결정 235 범위 밖 별도 시나리오).
- 포화 영향을 줄인 저부하 변수 비교, 실제 메시지 발생률에 근거한 층 2 부하 평가(결정 236 범위 밖).

