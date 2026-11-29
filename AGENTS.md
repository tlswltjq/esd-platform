# 작업 기준

Claude Code·Codex 등 이 저장소에서 일하는 모든 에이전트가 따르는 공통 규칙이다. (`CLAUDE.md`는 이 파일을 불러온다.)

## 1. 일하는 방식 — 판단은 사용자, 실행은 에이전트

1. 기능을 채팅으로 논의·구체화한 뒤, 실행에 앞서 고려할 문제를 제시한다.
2. 문제마다 **배경과 구체적 사례 → 현재 구현과 문제 → 해결 대안과 개발·운영·고객 관점의 트레이드오프 → 추천과 이유**를 설명한다. 핵심 정책은 한 번에 하나씩 다루고 사용자의 의견·선택을 기다린다. 추천은 구현·재작성 비용보다 아키텍처 정합성([판단 원칙](docs/architecture.md#판단-원칙-결정-147))을 앞에 두고 정하고, 비용은 트레이드오프로 적는다([결정 147](docs/decisions.md#architecture-first)).
3. 이미 합의한 정책은 다시 묻지 않는다. 미결 정책을 구현·테스트 기대값으로 먼저 확정하지 않는다.
4. 합의 뒤 TDD·구현·관련 검증은 에이전트가 맡는다.
5. 사용자가 선택하면 그 자리에서 [결정 기록](docs/decisions.md)에 아래 형식으로 남긴다. **"내 의견"은 사용자가 채팅에 쓴 말을 그대로 인용한다.** 요약·의역하지 않는다. 사용자가 추천을 그대로 수용했다면 그렇게 적는다.

```markdown
<a id="<식별자>"></a>
## <결정 제목>
- 문제: 한두 줄
- 선택지: A … / B … / C … (추천: B — 이유 한 줄)
- 내 의견: "<사용자 원문 인용>"
- 선택: A — 이유
- 구분: 직접 제안 | 추천과 다른 선택 | AI 주장 정정 | 추천 수용(조건 추가) | 추천 수용 | 사용자 선택(추천 없음) | 미확인(대화 원본 없음)
- 결과: PR #, 근거 색인 행
```

사용자의 판단 이력은 [판단 색인](docs/judgment-index.md)에 모은다. 새 결정이 색인 기준(비즈니스 영향·사용자 판단이 뚜렷함)에 맞으면 한 행을 추가한다.

새 결정은 번호 없이 영문 kebab 식별자(위 `<a id>`, 예: `spec-root`)로 쓰고, 대화와 문서에서 `결정 <식별자>`로 부른다. 링크는 `[결정 spec-root](docs/decisions.md#spec-root)`처럼 문구의 식별자와 앵커를 같게 쓴다. 번호 결정은 238에서 끝났고, 1~238은 번호 그대로 부른다. 식별자는 착수 때 예약하지 않는다. 겹치면 나중에 병합하는 쪽이 바꾼다. 식별자 중복·형식과 링크 일치는 CI의 `tools/ci/decision_numbers.py`가 검사한다([결정 decision-name-ids](docs/decisions.md#decision-name-ids)).

### 결정을 기다리는 동안 ([결정 118](docs/decisions.md#continuous-development))

- `tasks.md` 미완료 항목 중 정책 선택이 필요한 항목은 `[결정 필요]`로 표시한다. 사용자가 준비할 외부 자원(전용 PG 가맹점·공유 환경·실제 금융 동작 합의)이 필요한 항목은 `[외부 대기]`로 표시한다. 표시 없는 항목은 에이전트가 바로 진행할 수 있다.
- 다음 작업은 묻지 않고 고른다. 현재 단계와 그 작업 목록은 [로드맵 0절](docs/roadmap.md#scope-freeze)을 따른다. 동결 뒤 백로그(G1~G7의 남은 항목, 모듈 `tasks.md`의 `[결정 필요]`)는 현재 단계에 필요할 때만 꺼낸다([결정 201](docs/decisions.md#scope-freeze-verified-journeys)). 그 안에서 표시가 없고 선행 조건을 충족한 항목을 순서대로 고른다. 진행 중 정책 쟁점이 드러나면 그 항목에 `[결정 필요]`를 달고 멈춘다.
- 고르기 전에 `gh pr list --state open --limit 1000 --json number,isDraft,body`로(기본값은 30건만 가져온다) 열린 PR(draft 포함)의 `맡은 항목`을 확인하고, 겹치는 항목은 건너뛴다. 착수하면 바로 `tools/ci/start_task.py`로 착수 커밋·draft PR을 연다(`맡은 항목`에 항목 원문). draft에서도 push마다 CI `build`가 돈다. 검증을 마치면 `tools/ci/pr_finish.py ready`로 바꾼다([결정 137](docs/decisions.md#claim-draft-pr)·[결정 build-on-draft](docs/decisions.md#build-on-draft)·[결정 213](docs/decisions.md#ai-procedure-tools)).
- 근거 색인 행은 PR마다 `docs/evidence.d/<PR번호>.md`에 근거 색인 형식(다섯 칸)으로 쓴다. 코드 PR은 필수이고 review-gate가 검사한다. 조각은 접지 않는다. `docs/evidence.md`는 그 이전 기록으로 고정했고 고치지 않는다([결정 146](docs/decisions.md#evidence-fragments)·[결정 evidence-fragments-permanent](docs/decisions.md#evidence-fragments-permanent)).
- 결정 설명(위 2번 형식)은 미리 준비하되, 사용자에게는 한 번에 하나만 낸다. 답을 기다리는 동안 표시 없는 작업을 계속한다. 표시 없는 작업이 모두 막혔을 때만 멈추고 알린다.
- 작업 하나(PR 하나)가 끝나면 상태를 PR 본문과 `tasks.md`에 남기고, 다음 작업은 새 문맥에서 시작한다.

## 2. 문서 규칙 — 새 문서를 만들지 않는다

| 무엇 | 어디에 |
|---|---|
| 현재 계약·업무 규칙·남은 작업 | `specs/<모듈>/` (`requirements.md`·`design.md`·`tasks.md`) |
| 모듈 둘 이상에 걸친 계약(이벤트의 사실·소유자·소비자·키·순서·멱등, 모듈 간 흐름, 돈 불변식, 품질 목표)과 그 남은 작업 | `specs/platform/` (같은 세 파일). 모듈 스펙은 이 행을 링크하고 다시 적지 않는다([결정 151](docs/decisions.md#platform-spec)) |
| 왜 그렇게 했고 무엇을 버렸나 | [docs/decisions.md](docs/decisions.md) |
| 사용자의 판단 이력 | [docs/judgment-index.md](docs/judgment-index.md) |
| 검증 결과 (날짜·대상·수치·근거) | PR의 `docs/evidence.d/<PR번호>.md`에 **한 행**(접지 않는다). 2026-11-28까지의 기록은 [docs/evidence.md](docs/evidence.md) |
| 재현된 결함 | [docs/defects.md](docs/defects.md) (재현 테스트 필수) |
| 실험(성능·장애) | [docs/experiments.md](docs/experiments.md) |
| 단계·순서·완료 조건 | [docs/roadmap.md](docs/roadmap.md) |
| 작업 계획·진행 경위·검증 상세 | **PR 본문** ([템플릿](.github/pull_request_template.md)) |

- `*-plan.md`, `*-verification.md`, 세션 인계 문서를 새로 만들지 않는다. 계획과 검증 상세는 PR 본문에, 결과 한 줄은 근거 색인에 둔다. git 이력과 PR이 기록이다.
- 예외: `.claude/skills/<이름>/SKILL.md`는 `tools/ci/` 스크립트를 언제·어떻게 부르는지만 적는다. 판정 규칙은 스크립트와 그 테스트에만 둔다([결정 213](docs/decisions.md#ai-procedure-tools)).
- 기준 문서(아키텍처·서비스·보안·테스트·실행 안내·용어집·도메인·운영 절차서)는 고칠 수 있지만, 날짜별 진행 기록을 쌓지 않는다.
- 같은 내용을 두 곳에 쓰지 않는다. 다른 문서에 있으면 링크한다.

## 3. 코드 규칙

- 신규 구현과 수정·검증은 완료된 모듈의 계약을 기준으로 한다. 미완료 모듈은 호환성 유지·설계 제약·검증의 기준으로 삼지 않는다.
- 외부 연동 계약은 호출 모듈의 `core.port`에, HTTP·S3·PG·프레임워크 연동 구현은 `adapter`에 두고 `config`에서 조립한다.
- 외부 이벤트는 모듈 `api.listener`의 `*Mapper.from(...)`에서 헤더·본문·키를 검증해 내부 입력으로 변환한다. 업무 서비스와 도메인 모델은 외부 이벤트 전체를 입력받지 않는다. Inbox·잠금·업무 변경·Outbox의 트랜잭션 조율은 서비스가 맡는다.
- 설정 바인딩(`@ConfigurationProperties`, `@Value`)과 객체 조립은 `config`가 담당한다. 서비스·도메인·어댑터에는 필요한 값·클라이언트만 주입하고 바인딩 객체를 전달하지 않는다. 공통 라이브러리의 `*AutoConfiguration`도 조립 경계다.
- Java 지역·반복·리소스 변수는 명시적 타입으로 선언한다. `var`는 명시적 타입으로 표현할 수 없을 때만 쓰고 이유를 남긴다. 타입 이름이 길다는 이유로 `var`·`Object`·raw type으로 대체하지 않는다.
- 운영 코드와 테스트는 명시적 import와 단순 클래스명을 쓴다. 와일드카드 import(일반·정적)는 쓰지 않는다. 동명 타입 충돌 시에만 한쪽 FQN을 허용한다.
- 내부 입력은 생성 시 값의 유효성을 보장한다. 검증은 의미별 메서드로 표현하고, 공통 값 규칙은 모듈 내부의 작은 값 검증 객체에 둔다.
- 구조 규칙은 ArchUnit으로 강제한다([architecture.md](docs/architecture.md)). 규칙을 우회하지 말고, 규칙이 틀렸다면 규칙을 고치는 PR을 따로 낸다.

## 4. 모듈 책임

업무 모듈은 12개다(MVP 재작성 11개와, 결정 223으로 Gateway에서 나눈 웹 BFF). 각 모듈의 계약은 스펙을 정본으로 한다.

| 모듈 | 책임 |
|---|---|
| [auth](specs/auth/) | 계정·역할·OAuth2/OIDC 토큰, 비밀번호 복구, 운영자 계정 관리 |
| [web-bff](specs/web-bff/) | 브라우저의 유일한 입구: BFF 로그인·세션·토큰 보관·릴레이·CSRF, 외부 자격 증명 거절 |
| [gateway](specs/gateway/) | 내부 API 게이트웨이: BFF가 릴레이한 Bearer 검증, 역할별 경로 규칙·라우팅, 내부 API 차단 |
| [studio](specs/studio/) | 출시 상세·빌드, 심사/출시 요청·재요청·철회. 소유자는 JWT `sub`로 식별 |
| [review](specs/review/) | 불변 Project 스냅샷의 수동 승인·반려와 결과 발행 |
| [catalog](specs/catalog/) | 출시 스냅샷을 공개본으로 확정, 공개 상품·판매/노출 상태의 정본 |
| [store](specs/store/) | 공개 상품 조회 사본·검색, 자동 동기화·대조·복구 |
| [order](specs/order/) | 주문 스냅샷·청구액, 30분 승인 진행 기한, 결제 결과 반영, 환불 접수·자격 |
| [payment](specs/payment/) | 결제 접수·PG 승인/조회·미확정 재개, 웹훅, 환불 실행 |
| [license](specs/license/) | 구매 근거·보유권·라이브러리, 정지/복구 |
| [download](specs/download/) | 보유권·현재 공개 빌드 확인, ZIP 만료 URL |
| [settlement](specs/settlement/) | 매출 배분·PG 비용·월 마감·환불 조정·PG 대사. Payment를 경유하지 않음 |

PG 어댑터와 외부 모의 PG(`simulators/mock-pg`)는 걷어냈다([결정 remove-pg-adapters](docs/decisions.md#remove-pg-adapters)). 그동안 payment는 프로세스 안에서 모든 결제를 바로 승인하고([결정 in-process-pg-approval](docs/decisions.md#in-process-pg-approval)), settlement는 떠 있되 PG 포트가 "제공 안 함"이고 이벤트 소비를 끈다([결정 settlement-consumption-off](docs/decisions.md#settlement-consumption-off)).

## 5. 실행·검증 환경

- worktree에서 MinIO를 쓰는 통합 테스트를 돌릴 때, MinIO 빌드 입력을 바꾸지 않았다면 이미 만든 이미지를 다시 쓴다([testing.md](docs/testing.md#minio-image)).
- 빌드·테스트·서비스 실행과 인프라 검증은 로컬 호스트에서 수행한다.
- 검증마다 작업 디렉터리·포트·DB·컨테이너를 격리하고, 기존 컨테이너·볼륨·공유 자료를 실행 전후 대조해 보존한다(`tools/ci/measure_guard.py`). Gradle 테스트 통과는 `tools/ci/gradle_result.py`의 판정으로만 보고한다([결정 213](docs/decisions.md#ai-procedure-tools)).
- 테스트 범위·실행 명령은 [testing.md 앞의 바뀐 범위별 검증](docs/testing.md#scope-index)에서 고르고, 병목 진단은 그 본문을 따른다([결정 214](docs/decisions.md#agent-context-cost)). 관련 단위·아키텍처 검사 → 필요한 통합 검증 → 최종 게이트 순서로 실행하고, 변경하지 않은 범위의 전체 검증을 이유 없이 반복하지 않는다.
- 실제 금융 동작(PortOne TEST 결제·환불)은 사용자와 합의한 사례에서만 실행한다.
- `main`은 PR과 CI `build` 통과로만 바뀐다([결정 107](docs/decisions.md#main-branch-protection)). 규칙셋을 끄거나 고치는 일은 사용자 지시가 있을 때만 한다. main CI가 실패하면 다음 작업보다 먼저 원인을 확인해 고치고, 재현되면 [결함 대장](docs/defects.md)에 남긴다. main CI가 실패해 있는 동안은 그 실패를 고치는 PR(본문에 `- main CI 복구: <실패한 run URL>` 줄을 적는다)만 병합한다([결정 stop-merge-on-red-main](docs/decisions.md#stop-merge-on-red-main)).
- CI 테스트가 가끔 실패해도 자동 재시도나 격리를 하지 않는다. 병합이 막히면 실패한 작업만 한 번 다시 돌릴 수 있다. 이때 실패한 테스트와 run을 PR 본문에 적고, 재현 테스트와 함께 결함 대장에 올려 고친다([결정 113](docs/decisions.md#flaky-tests)).
- 계획·코드 작성·수정·테스트 등 작업의 대부분은 Claude가 하고, 교차 리뷰는 Codex가 맡는다([결정 117](docs/decisions.md#review-roles)).
- 변경 파일이 모두 `*.md`인 PR이 아니면, 병합 전에 구현한 모델과 다른 모델(Codex)이 독립 문맥(읽기 전용)으로 교차 리뷰한다([결정 108](docs/decisions.md#cross-review-before-merge)). 지적과 판정은 PR 본문 `리뷰 판정`에 적고, 지적이 없으면 리뷰어와 "지적 없음"을 적는다. 필수 검사 `review-gate`가 이 표를 확인한다([결정 109](docs/decisions.md#review-gate)). AI 초안이 `부분 반영`·`기각`이거나, 정책을 바꾸는 지적은 사용자가 판정하고 `(사용자 확정: "<원문>")`을 붙인다. 그 밖의 채택은 high라도 `채택 (AI 판정)`으로 적는다. high는 완료 보고에서 따로 알린다. 사용자 판정이 남아 있으면 병합하지 않는다([결정 112](docs/decisions.md#review-judge)·[결정 ai-judges-adopted-high](docs/decisions.md#ai-judges-adopted-high)).
- Codex 교차 리뷰는 추론 수준 `high`로 한다. 입력은 `tools/ci/review_packet.py`가 만든 리뷰 묶음(AGENTS 3절, 이 PR의 결정 원문, 언급된 R 절, diff)이다. 재리뷰는 `--since <리뷰한 커밋> --previous <이전 지적>`으로 그 뒤 차분과 이전 지적만 넘긴다. 재리뷰는 2회까지 한다. 재리뷰 2회차에서 나온 medium·low(지적 칸에 `재리뷰 2`)는 고치지 않고 `할 일로 이관`(옮긴 `tasks.md` 또는 `D-NNN`을 함께 적는다)하고 사용자의 확인으로 넘긴다. high는 상한 없이 그 PR에서 고친다([결정 rereview-cap-two](docs/decisions.md#rereview-cap-two)). 묶음이 300KB를 넘으면 도구가 문서 diff를 목록으로 바꾸고([결정 packet-size-cap](docs/decisions.md#packet-size-cap)), 그래도 리뷰어 입력 한도를 넘으면 통째로 지운 파일의 diff도 목록으로 바꾼다([결정 packet-deleted-files](docs/decisions.md#packet-deleted-files)). Codex는 테스트를 실행하지 않고 CI 결과를 근거로 쓴다([결정 145](docs/decisions.md#review-packet)). 리뷰는 CI가 끝나기를 기다리지 않고 push 직후에 시작한다. CI가 실패해 고치면 그 차분을 재리뷰로 넘긴다([결정 review-parallel-with-ci](docs/decisions.md#review-parallel-with-ci)). 호출과 실제 모델·추론 수준 확인은 `tools/ci/cross_review.py`로 하고([cross-review](.claude/skills/cross-review/SKILL.md)), 확인을 통과한 리뷰어 줄과 `리뷰한 커밋:` 줄을 `리뷰 판정`에 적는다([결정 237](docs/decisions.md#cross-review-invocation)). 그 커밋 뒤에 PR이 바꾼 코드 파일이 달라지면 `review-gate`가 실패하므로 재리뷰를 받는다. main을 병합해 들어온, PR이 바꾸지 않은 파일은 세지 않는다([결정 review-gate-reviewed-commit](docs/decisions.md#review-gate-reviewed-commit)).
- 코드 PR은 본문 `읽는 순서`에 먼저 읽을 파일(순서대로)과 훑어봐도 되는 기계적 변경, 바뀐 계약, 직접 돌려볼 명령을 적는다. 바뀐 코드 파일을 하나도 짚지 않으면 `review-gate`가 실패한다. 이 절은 리뷰 묶음에 주장으로 실려 리뷰어가 분류를 diff와 대조한다([결정 pr-reading-guide](docs/decisions.md#pr-reading-guide)).
- PR이 필수 검사(`build`·`review-gate`)를 통과하고 `mergeStateStatus`가 `CLEAN`이며 draft가 아니고 사용자 판정이 남아 있지 않으면 병합할 수 있는 상태다. **병합은 사용자가 PR을 직접 확인한 뒤에 한다. 에이전트는 병합하지 않는다**(문서만 바꾼 PR도 같다). 에이전트는 PR을 ready로 바꾸고 조건 충족을 확인한 뒤 PR 주소를 알리고, 기다리는 동안 다음 작업을 계속한다. `gh pr merge`를 부르지 않고, 사용자가 채팅에서 그 PR의 병합을 지시한 경우에만 대신 병합한다([결정 user-merges-without-account-split](docs/decisions.md#user-merges-without-account-split)·[결정 approve-every-pr](docs/decisions.md#approve-every-pr)·[결정 no-open-pr-cap](docs/decisions.md#no-open-pr-cap)). 이 조건의 판정(head에서 가장 최근 build, main CI 상태 등)과 CI 대기는 `tools/ci/pr_finish.py`로 한다([결정 213](docs/decisions.md#ai-procedure-tools)). 다른 세션이 작업 중인 브랜치에는 커밋·main 병합·번호 변경을 하지 않고 그 세션에 맡긴다.
- Codex 사용 한도를 아낀다. 관련된 작은 수정은 한 PR로 묶고, 재리뷰는 앞선 리뷰 이후 바뀐 diff만 맡긴다. 한도에 걸리면 PR을 리뷰 대기로 두고 다음 작업을 계속한다. 한도가 풀리면 쌓인 PR을 리뷰한다. 리뷰 없이 병합하지 않는다.

## 6. 현재 상태

- 범위는 [결정 201](docs/decisions.md#scope-freeze-verified-journeys)로 동결했다. 현재 단계·완료 조건·백로그와 다음 작업은 [로드맵 0절](docs/roadmap.md#scope-freeze)을 따른다. 이 절에는 진행 경위를 쌓지 않는다.
