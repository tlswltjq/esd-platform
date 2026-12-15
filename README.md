# esd

게임 등록·심사·출시, 구매·결제, 보유권·다운로드, 정산을 다루는 게임 스토어 백엔드를 바탕부터 단계별로 다시 구현한다.
원본은 [esd-platform](https://github.com/tlswltjq/esd-platform)이다. 도메인은 유지하고, 기술과 구조는 단계마다 이유를 대고 정한다.

## 구성

서비스마다 폴더 하나, 폴더마다 독립 Gradle 빌드다. 서비스 사이에 코드를 공유하지 않는다.

| 폴더 | 서비스 | 포트 | 상태 |
|---|---|---|---|
| `gateway/` | 밖에서 들어오는 요청의 입구 | 8080 | 3단계: 라우팅, 토큰 검사, 오류 응답 정책, traceId |
| `auth/` | 계정·역할·로그인 | 8091 | 3단계: 계정 가입, 로그인, 토큰 검사, 내 계정 조회 |

밖에는 `gateway`의 포트만 연다. 뒤 서비스의 포트는 열지 않는다.

## 실행

```bash
cd auth      # 또는 cd gateway
./gradlew build      # 컴파일과 전체 테스트
./gradlew unitTest   # auth만. DB가 필요 없는 테스트만 돌린다. Docker가 없어도 된다
```

JDK 21이 없으면 Gradle이 내려받는다. `auth`의 DB를 쓰는 테스트는 PostgreSQL을 Docker 컨테이너로 띄운다. `gateway`의 테스트는 Docker가 필요 없다. PR마다 CI가 전체 테스트를 돌린다.

### 함께 띄우기

`auth`가 기동하려면 PostgreSQL이 있어야 한다. 테이블은 기동할 때 Flyway가 만든다. 설정은 환경 변수로 준다.

| 서비스 | 환경 변수 | 뜻 | 예 |
|---|---|---|---|
| `auth` | `SPRING_DATASOURCE_URL` | JDBC 주소 | `jdbc:postgresql://localhost:5432/auth` |
| `auth` | `SPRING_DATASOURCE_USERNAME` | DB 사용자 | |
| `auth` | `SPRING_DATASOURCE_PASSWORD` | DB 비밀번호 | |
| `auth` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. `키 식별자:비밀 값`을 쉼표로 잇는다. 없으면 뜨지 않는다 | `k1:<base64>` |
| `gateway` | `AUTH_URL` | `auth`의 주소 | `http://localhost:8091` |
| `gateway` | `AUTH_INTERNAL_TOKEN_KID` | `auth`에게 보낼 내부 토큰에 서명하는 키의 식별자 | `k1` |
| `gateway` | `AUTH_INTERNAL_TOKEN_KEY` | 그 키의 비밀 값 | `<base64>` |

비밀 값은 32바이트 이상의 무작위 값을 base64로 적은 것이다. `gateway`의 키 식별자와 비밀 값이 `auth`의 `INTERNAL_TOKEN_KEYS`에 같은 짝으로 들어 있어야 한다.

```bash
KEY=$(openssl rand -base64 32)

# 터미널 1
cd auth && INTERNAL_TOKEN_KEYS="k1:$KEY" ./gradlew bootRun    # DB 환경 변수도 함께 준다
# 터미널 2
cd gateway && AUTH_URL=http://localhost:8091 AUTH_INTERNAL_TOKEN_KID=k1 AUTH_INTERNAL_TOKEN_KEY="$KEY" ./gradlew bootRun

# 요청은 게이트웨이(8080)로 보낸다
curl localhost:8080/actuator/health
curl -i localhost:8080/accounts -H 'Content-Type: application/json' \
  -d '{"loginId":"user_01","type":"MEMBER","email":"user@example.com","password":"password-1234"}'
curl -i localhost:8080/login -H 'Content-Type: application/json' \
  -d '{"loginId":"user_01","password":"password-1234"}'
curl -i localhost:8080/accounts/me -H 'Authorization: Bearer <로그인에서 받은 accessToken>'
```

## gateway

밖에서 들어오는 요청의 입구다. 네 가지를 한다.

1. **라우팅**: 아래 목록의 경로와 메서드만 뒤 서비스로 넘긴다. 나머지는 `404`다. 목록은 `gateway`의 `routing/Routes.kt`에 있다.
2. **토큰 검사**: 로그인이 필요한 경로는 `Authorization: Bearer <액세스 토큰>`을 `auth`에 물어 확인한다. 요청마다 묻는다. 통과하면 서명한 내부 토큰을 실어 넘긴다.
3. **오류 응답의 일반 정책**: 뒤 서비스의 5xx는 내용을 숨기고, 4xx는 허용한 필드만 넘긴다.
4. **traceId**: 요청마다 새로 시작해 뒤 서비스에 전파한다. 밖에서 들어온 추적 헤더는 이어받지 않는다.

| 밖의 요청 | 넘기는 곳 | 로그인 |
|---|---|---|
| `POST /accounts` | `auth` | 필요 없음 |
| `POST /login` | `auth` | 필요 없음 |
| `GET /accounts/me` | `auth` | 필요 |

| 상황 | 응답 |
|---|---|
| 액세스 토큰이 없거나, 틀렸거나, 만료됨 | `401` `GATEWAY-001`. 셋을 구분하지 않는다 |
| 목록에 없는 경로나 메서드 | `404` `GATEWAY-002` |
| 뒤 서비스에 닿지 못함, 알 수 없는 답 | `502` `GATEWAY-003` |
| 뒤 서비스가 시간 안에 답하지 않음 (연결 1초, 응답 5초) | `504` `GATEWAY-004` |
| 뒤 서비스의 5xx | 같은 상태 코드, `GATEWAY-005`. 뒤 서비스의 본문과 코드는 버린다 |
| 뒤 서비스의 4xx | 같은 상태 코드, 뒤 서비스의 코드(예: `AUTH-004`). `type`, `title`, `status`, `detail`, `code`, `traceId`만 넘긴다 |
| 뒤 서비스의 4xx가 약속한 모양이 아님 | 같은 상태 코드, `GATEWAY-006` |

오류 코드의 목록은 `gateway`의 `error/ErrorCode.kt`에 있다.

- 게이트웨이가 확인하는 것은 "누구인가"까지다. 그 계정이 무엇을 할 수 있는지는 자원을 가진 서비스가 확인한다.
- 토큰 검사에서 `auth`에 닿지 못하면 `401`이 아니라 `502`나 `504`다. 멀쩡한 토큰을 가진 사용자를 로그아웃된 것처럼 다루지 않는다.
- 재시도, 서킷 브레이커, 요청 횟수 제한, CORS, 쿠키는 없다.
- 네 개의 레이어("코드 규칙")를 적용하지 않는다. DB도 업무 흐름도 없어서 Business와 Data Access에 들어갈 것이 없다. 패키지는 하는 일로 나눈다(`routing`, `authn`, `error`). 다른 서비스를 부르는 호출을 인터페이스로 분리하는 규칙은 따른다(`TokenIntrospector`).

(근거: [#9][issue-9])

## auth

| 요청 | 성공 | 실패 |
|---|---|---|
| `POST /accounts` 가입. 로그인 아이디, 타입, 이메일, 비밀번호를 받는다 | `201`과 계정 id | 입력이 규칙에 맞지 않으면 `400`, 이미 쓰이는 아이디이거나 같은 타입으로 이미 가입된 이메일이면 `409` |
| `POST /login` 로그인. 로그인 아이디와 비밀번호를 받는다 | `200`과 액세스 토큰, 유효 시간(초) | 아이디가 없거나 비밀번호가 틀리면 `401`. 둘을 구분하지 않는다 |
| `GET /accounts/me` 내 계정 | `200`과 계정 id, 로그인 아이디, 타입, 이메일 | 내부 토큰이 없거나 확인에 실패하면 `401` |
| `POST /tokens/introspect` 토큰 검사 | 항상 `200`. 유효하면 `active: true`와 계정 id, 계정 타입, 만료 시각. 아니면 `active: false` | |

오류 코드의 목록은 `auth`의 `api/ErrorCode.kt`에 있다.

- 계정에는 타입이 하나 있다. `MEMBER`(구매자)와 `CREATOR`(창작자) 중에서 가입할 때 고르고, 바꿀 수 없다. 둘을 겸하려면 계정을 둘 만든다. 심사자와 운영자 타입은 아직 없다.
- 로그인 아이디는 사람이 로그인할 때 치는 값이다. 영문 소문자, 숫자, 밑줄로 4~20자이고 전체에서 유일하다. 대문자로 보내면 소문자로 바꿔 저장한다.
- 이메일은 로그인에 쓰지 않는다. 같은 타입 안에서만 유일해서, 한 이메일로 구매자 계정과 창작자 계정을 따로 가질 수 있다. 이메일이 본인 것인지 확인하는 절차는 아직 없다.
- 비밀번호는 12자 이상이고 UTF-8로 72바이트 이하다. 하한은 원본과 같고, 상한은 BCrypt가 앞 72바이트만 쓰기 때문이다.
- 계정 id는 `usr_` 뒤에 무작위 16진수 32자가 붙은 문자열이다. 가입할 때 한 번 정하고 바꾸지 않는다. 다른 서비스는 이 값으로 계정을 가리킨다. 식별자는 이것 하나다.
- 액세스 토큰은 뜻이 없는 무작위 값이고 한 시간 동안 유효하다. DB에는 해시만 저장한다.
- 토큰 갱신과 로그아웃은 아직 없다.
- `POST /tokens/introspect`는 게이트웨이만 부르는 API다. 밖에 열지 않는다. 없는 토큰과 만료된 토큰을 구분하지 않는다.
- `GET /accounts/me`는 액세스 토큰을 직접 받지 않는다. 게이트웨이가 액세스 토큰을 검사한 뒤 서명해 넘기는 내부 토큰(`X-Internal-Token` 헤더)에서 계정을 읽는다.
- 로그인 시도 횟수를 제한하지 않는다. 무차별 대입을 막는 장치가 아직 없다.

(근거: [#7][issue-7], [#9][issue-9], [esd-platform #306][issue-306])

### 내부 토큰

게이트웨이는 액세스 토큰을 검사한 뒤, 누구의 요청인지를 서명한 내부 토큰에 담아 뒤 서비스로 넘긴다. 뒤 서비스는 서명을 확인한 뒤에만 그 계정 id와 계정 타입을 쓴다.

| 항목 | 값 |
|---|---|
| 헤더 | `X-Internal-Token` |
| 형식과 서명 | JWT, HS256. 키는 뒤 서비스마다 다르다 |
| `kid` | 서명한 키의 식별자. 확인하는 쪽은 키 둘을 함께 둘 수 있다 |
| `iss` | `gateway` |
| `aud` | 받는 서비스의 이름(예: `auth`). 다른 서비스에게 간 토큰은 받지 않는다 |
| `sub` | 계정 id |
| `account_type` | 계정 타입(`MEMBER`, `CREATOR`). 가입 뒤에 바뀌지 않는 값이라 토큰에 실어도 낡지 않는다 |
| `exp` | 발급 뒤 60초 |

- 확인하는 코드는 서비스마다 다시 쓴다. 공유하는 것은 위의 약속이다.
- 키를 바꾸는 순서: 뒤 서비스에 새 키를 더한다 → 게이트웨이가 새 키로 서명한다 → 뒤 서비스에서 옛 키를 뺀다.
- 내부 토큰이 확인해 주는 것은 "누구이고 어떤 타입의 계정인가"까지다. 그 계정이 무엇을 할 수 있는지는 자원을 가진 서비스가 확인한다. 창작자만 쓰는 API라면 그 서비스가 `account_type`을 본다.
- `auth`는 자기 DB에 타입이 있어서 `account_type`을 읽지 않는다.
- 서명은 위조를 막는다. 내부 통신을 엿본 사람이 60초 안에 그대로 다시 보내는 것은 막지 못한다.
- 뒤 서비스의 포트는 밖에 열지 않는다. 가입, 로그인, 토큰 검사처럼 내부 토큰 없이 부르는 API는 포트에 직접 닿으면 부를 수 있다.

(근거: [#9][issue-9])

## 코드 규칙

서비스의 코드는 기본으로 네 개의 개념 레이어로 나눈다. 이 구분이 맞지 않는 서비스는 다르게 가되, 그 이유를 이슈로 남긴다.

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

패키지는 넷으로 나눈다. 레이어 하나에 패키지 하나가 대응한다.

| 패키지 | 레이어 | 클래스 이름 |
|---|---|---|
| `api` | Presentation | `...Controller`, 요청·응답 타입 |
| `application` | Business | 기능 하나에 클래스 하나. 동사로 시작한다 (`RegisterAccount`, `Login`, `GetMyAccount`) |
| `domain` | Implement | 맡은 일을 이름 끝에 적는다 (`AccountReader`, `AccountAppender`, `PasswordHasher`) |
| `storage` | Data Access | `...Entity`, `...Repository` |

- Business 클래스는 `@Service`이고 공개 메서드는 `execute` 하나다. 그 기능의 흐름만 적는다.
- Implement 클래스는 `@Component`다. `domain`의 나머지 타입(값, 예외)은 레이어 사이를 오가는 타입이다.
- 트랜잭션은 Business에서 연다. 여러 DB 작업을 하나로 묶어야 할 때만 연다.
- 참조 규칙과 패키지 배치는 테스트(`LayerRulesTest`, ArchUnit)가 검사한다.

(근거: [#4][issue-4], [#306][issue-306])

### 오류 응답

오류는 모두 같은 모양으로 돌려준다. RFC 9457(Problem Details)의 필드에 `code`와 `traceId`를 더하고, `application/problem+json`으로 보낸다.

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "같은 계정 타입으로 이미 가입된 이메일입니다.",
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
[issue-9]: https://github.com/tlswltjq/esd/issues/9
[issue-306]: https://github.com/tlswltjq/esd-platform/issues/306
[issues]: https://github.com/tlswltjq/esd/issues?q=is%3Aissue
