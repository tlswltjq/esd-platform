# esd

게임 등록·심사·출시, 구매·결제, 보유권·다운로드, 정산을 다루는 게임 스토어 백엔드를 바탕부터 단계별로 다시 구현한다.
원본은 [esd-platform](https://github.com/tlswltjq/esd-platform)이다. 도메인은 유지하고, 기술과 구조는 단계마다 이유를 대고 정한다.

## 구성

서비스마다 폴더 하나, 폴더마다 독립 Gradle 빌드다. 서비스 사이에 코드를 공유하지 않는다.

| 폴더 | 서비스 | 포트 | 상태 |
|---|---|---|---|
| `auth/` | 계정·역할·로그인 | 8091 | 2단계: 계정 가입, 로그인 |

## 실행

```bash
cd auth
./gradlew build      # 컴파일과 전체 테스트. Docker가 있어야 한다
./gradlew unitTest   # DB가 필요 없는 테스트만. Docker가 없어도 된다
```

JDK 21이 없으면 Gradle이 내려받는다. DB를 쓰는 테스트는 PostgreSQL을 Docker 컨테이너로 띄운다. PR마다 CI가 전체 테스트를 돌린다.

기동하려면 PostgreSQL이 있어야 한다. 접속 정보는 환경 변수로 준다. 테이블은 기동할 때 Flyway가 만든다.

| 환경 변수 | 뜻 | 예 |
|---|---|---|
| `SPRING_DATASOURCE_URL` | JDBC 주소 | `jdbc:postgresql://localhost:5432/auth` |
| `SPRING_DATASOURCE_USERNAME` | DB 사용자 | |
| `SPRING_DATASOURCE_PASSWORD` | DB 비밀번호 | |

```bash
./gradlew bootRun
curl localhost:8091/actuator/health
curl -i localhost:8091/accounts -H 'Content-Type: application/json' \
  -d '{"email":"user@example.com","password":"password-1234"}'
curl -i localhost:8091/login -H 'Content-Type: application/json' \
  -d '{"email":"user@example.com","password":"password-1234"}'
```

| 요청 | 성공 | 실패 |
|---|---|---|
| `POST /accounts` 가입 | `201`과 계정 id | 입력이 규칙에 맞지 않으면 `400`, 이미 가입된 이메일이면 `409` |
| `POST /login` 로그인 | `200`과 액세스 토큰, 유효 시간(초) | 이메일이 없거나 비밀번호가 틀리면 `401`. 둘을 구분하지 않는다 |

오류 코드의 목록은 `auth`의 `api/ErrorCode.kt`에 있다.

- 액세스 토큰은 뜻이 없는 무작위 값이고 한 시간 동안 유효하다. DB에는 해시만 저장한다.
- 토큰을 검사하는 API, 토큰 갱신, 로그아웃은 아직 없다.
- 로그인 시도 횟수를 제한하지 않는다. 무차별 대입을 막는 장치가 아직 없다.

(근거: [#7][issue-7])

## 코드 규칙

서비스의 코드는 기본으로 네 개의 개념 레이어로 나눈다. 레이어는 역할의 구분이고, 패키지 배치와는 별개로 본다. 이 구분이 맞지 않는 서비스는 다르게 가되, 그 이유를 이슈로 남긴다.

| 레이어 | 맡는 일 | 예 |
|---|---|---|
| Presentation | 외부 요청을 받고 응답을 만든다 | 컨트롤러, 요청·응답 타입 |
| Business | 업무의 흐름을 적는다. 상세 구현을 몰라도 흐름이 읽혀야 한다 | 서비스 |
| Implement | 업무를 이루는 상세 구현 로직을 가진 도구 클래스 | 조회, 저장, 검증을 맡는 클래스 |
| Data Access | DB나 다른 서비스 같은 자원에 접근한다 | 리포지토리, 다른 서비스 클라이언트 |

레이어 사이의 참조는 네 가지 규칙을 따른다.

1. 위에서 아래로만 참조한다.
2. 아래 레이어는 위 레이어를 참조하지 않는다.
3. 레이어를 건너뛰지 않는다. Business는 Data Access를 직접 참조하지 않고 Implement를 거친다.
4. 같은 레이어끼리는 참조하지 않는다. Implement만 예외로 서로 참조할 수 있다.

- 다른 서비스를 부르는 호출은 인터페이스로 분리한다.
- DB, 파일 저장소, 메일에는 인터페이스를 따로 만들지 않는다.

(근거: [#1][issue-1])

패키지는 셋으로 나눈다. Business와 Implement는 같은 `domain` 패키지에 두고 애너테이션으로 가린다.

| 패키지 | 레이어 | 가리는 기준 |
|---|---|---|
| `api` | Presentation | 패키지 |
| `domain` | Business | `@Service` 클래스 |
| `domain` | Implement | `@Component` 클래스 |
| `storage` | Data Access | 패키지 |

- `domain`의 나머지 타입(값, 예외)은 레이어 사이를 오가는 타입이다.
- 트랜잭션은 Business에서 연다. 여러 DB 작업을 하나로 묶어야 할 때만 연다.
- 참조 규칙은 테스트(`LayerRulesTest`, ArchUnit)가 검사한다.

(근거: [#4][issue-4])

### 오류 응답

오류는 모두 같은 모양으로 돌려준다. RFC 9457(Problem Details)의 필드에 `code`와 `traceId`를 더하고, `application/problem+json`으로 보낸다.

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "이미 가입된 이메일입니다.",
  "code": "AUTH-004",
  "traceId": "6756f1a2b3c4d5e6"
}
```

- `code`는 `서비스-번호`다. 서비스마다 한 곳에 모아 두고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
- `detail`은 코드마다 고정된 문구다. 입력값과 예외 메시지를 넣지 않는다.
- 5xx는 원인을 응답에 싣지 않는다. 원인은 로그에 남기고 `traceId`로 찾는다.
- `instance`는 싣지 않는다.
- 예외를 응답으로 바꾸는 일은 Presentation이 맡는다. `domain`의 예외는 HTTP를 모른다.

(근거: [#4][issue-4])

## 문서

결정과 그 근거는 이슈와 PR에 기록한다. [이슈 목록][issues]에서 볼 수 있다.

[issue-1]: https://github.com/tlswltjq/esd/issues/1
[issue-4]: https://github.com/tlswltjq/esd/issues/4
[issue-7]: https://github.com/tlswltjq/esd/issues/7
[issues]: https://github.com/tlswltjq/esd/issues?q=is%3Aissue
