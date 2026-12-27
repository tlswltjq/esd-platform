# esd

게임 등록·심사·출시, 구매·결제, 보유권·다운로드, 정산을 다루는 게임 스토어 백엔드를 바탕부터 단계별로 다시 구현한다.
원본은 [esd-platform](https://github.com/tlswltjq/esd-platform)이다. 도메인은 유지하고, 기술과 구조는 단계마다 이유를 대고 정한다.

## 구성

서비스마다 폴더 하나, 폴더마다 독립 Gradle 빌드다. 서비스는 다른 서비스의 코드를 참조하지 않는다. 업무를 모르는 기술 코드만 `libs/`의 library로 함께 쓴다([공유 library](#공유-library)).

| 폴더 | 서비스 | 포트 | 상태 |
|---|---|---|---|
| `gateway/` | 밖에서 들어오는 요청의 입구 | 8080 | 4단계: 라우팅, 토큰 검사, 오류 응답 정책, traceId |
| `auth/` | 계정·역할·로그인 | 8091 | 3단계: 계정 가입, 로그인, 토큰 검사, 내 계정 조회 |
| `studio/` | 창작자의 프로젝트·심사 요청·출시 요청 | 8092 | 6단계: 프로젝트, 스토어 페이지, 빌드 기록, 심사 요청, 출시 요청 |
| `review/` | 심사자의 심사 | 8093 | 5단계: `studio`가 넘기는 심사 요청을 받아 저장한다. 심사자가 목록과 상세를 보고 승인하거나 반려하고, 판정 결과를 outbox로 `studio`에 전달한다 |
| `catalog/` | 출시된 상품의 정본 | 8094 | 6단계: `studio`의 출시 요청을 받아 상품으로 저장한다. 외부에 노출하지 않는다 |
| `store/` | 출시된 상품의 조회 | 8095 | 7단계: `catalog`를 polling해 상품 사본을 동기화하고, 상품 목록·검색, 상세, 장르를 인증 없이 조회한다 |
| `order/` | 구매자의 주문 | 8096 | 8단계: `catalog`에서 상품을 읽어 주문을 만들고, 구매자가 자기 주문을 조회한다 |
| `license/` | 구매한 게임의 보관함과 보유권 | 8098 | `order`가 알린 결제 완료를 받아 구매분을 보관함에 넣는다([#529][issue-529]). 구매자는 보관함을 보고 구매분을 등록한다([#530][issue-530]). `gateway`의 route는 아직 없다([#531][issue-531]) |
| `payment/` | 재화(캐시)와 주문 결제 | 8097 | 9단계: 구매자가 재화를 충전하고, 잔액을 조회하고, 주문을 재화로 결제한다 |

`e2e/`는 서비스가 아니다. 서비스를 함께 띄워 검증하는 테스트다([서비스를 함께 띄우는 테스트](#서비스를-함께-띄우는-테스트)).

밖에는 `gateway`의 포트만 연다. 뒤 서비스의 포트는 열지 않는다.

저장소의 맨 위에도 `settings.gradle.kts`가 있다. 서비스의 빌드를 나란히 불러오는 묶음(composite build)이고, 저장소를 통째로 IDE로 열면 서비스가 각각 모듈로 보이게 하려는 것이다. 빌드를 하나로 합친 것이 아니어서 맨 위에는 `build.gradle.kts`가 없고, 공통 플러그인이나 의존성도 두지 않는다.

## 실행

```bash
cd auth      # 또는 cd gateway, cd studio, cd review, cd catalog, cd store, cd order, cd payment, cd license
./gradlew build      # 컴파일과 전체 테스트
./gradlew unitTest   # auth, studio, review, catalog, store, order, payment, license만. DB가 필요 없는 테스트만 돌린다. Docker가 없어도 된다
```

맨 위에서 돌릴 때는 서비스 이름을 앞에 붙인다(예: `./gradlew :auth:build`). CI는 서비스 폴더에서 돌린다. library는 `cd libs/outbox && ./gradlew build`로 따로 돌린다. library를 참조하는 서비스를 빌드하면 library도 함께 컴파일된다.

MySQL과 Kafka는 `docker compose up -d`로 띄운다(`docker-compose.yml`). MySQL은 `localhost:3306`이고 서비스별 database 8개와 계정 `esd`/`esd`가 만들어진다(`docker/mysql/init.sql`). 데이터는 volume에 남고 `docker compose down -v`로 지운다. Kafka는 `localhost:9092`다. `payment`, `order`, `review`, `studio`가 Kafka를 쓴다([#447][issue-447], [#448][issue-448], [#449][issue-449]). broker가 없어도 뜨지만 결제 결과, 심사 요청, 심사 결과가 전달되지 않는다. 테스트는 Docker 없이 도는 embedded broker를 쓴다.

JDK 21이 없으면 Gradle이 내려받는다. `auth`, `studio`, `review`, `catalog`, `store`, `order`, `payment`, `license`의 DB를 쓰는 테스트는 DB를 Docker 컨테이너로 띄운다. DB는 MySQL 8.4다([#492][issue-492]). `gateway`의 테스트는 Docker가 필요 없다. PR마다 CI가 전체 테스트를 돌린다.

### 함께 띄우기

`auth`, `studio`, `review`, `catalog`, `store`, `order`, `payment`, `license`가 기동하려면 DB가 있어야 한다(MySQL 8.4. [DB](#db)). 서비스마다 데이터베이스를 따로 둔다. 테이블은 기동할 때 Flyway가 만든다. 설정은 환경 변수로 준다.

| 서비스 | 환경 변수 | 뜻 | 예 |
|---|---|---|---|
| `auth` | `SPRING_DATASOURCE_URL` | JDBC 주소 | `jdbc:mysql://localhost:3306/auth` |
| `auth` | `SPRING_DATASOURCE_USERNAME` | DB 사용자 | `esd` |
| `auth` | `SPRING_DATASOURCE_PASSWORD` | DB 비밀번호 | `esd` |
| `auth` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. `키 식별자:비밀 값`을 쉼표로 잇는다. 없으면 뜨지 않는다 | `k1:<base64>` |
| `auth` | `REVIEWER_LOGIN_ID`, `REVIEWER_EMAIL`, `REVIEWER_PASSWORD` | 기동할 때 만들 심사자 계정. 셋 다 비우면 만들지 않는다. 일부만 적거나 가입 규칙에 맞지 않으면 뜨지 않는다 | |
| `gateway` | `AUTH_URL` | `auth`의 주소 | `http://localhost:8091` |
| `gateway` | `AUTH_INTERNAL_TOKEN_KID` | `auth`에게 보낼 내부 토큰에 서명하는 키의 식별자 | `k1` |
| `gateway` | `AUTH_INTERNAL_TOKEN_KEY` | 그 키의 비밀 값 | `<base64>` |
| `studio` | `SPRING_DATASOURCE_URL`, `..._USERNAME`, `..._PASSWORD` | `auth`와 같은 뜻. 데이터베이스는 따로 둔다 | `jdbc:mysql://localhost:3306/studio` |
| `studio` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. `발급자:키 식별자:비밀 값`을 쉼표로 잇는다. 발급자를 적지 않은 항목은 `gateway`의 키다. | `k1:<base64>` |
| `studio` | `STUDIO_OUTBOX_INTERVAL`, `STUDIO_OUTBOX_ENABLED` | outbox relay의 간격(기본 `1s`)과 주기 실행 여부(기본 `true`) | `1s`, `true` |
| `review` | `SPRING_DATASOURCE_URL`, `..._USERNAME`, `..._PASSWORD` | `auth`와 같은 뜻. 데이터베이스는 따로 둔다 | `jdbc:mysql://localhost:3306/review` |
| `review` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. `발급자:키 식별자:비밀 값`을 쉼표로 잇는다. 발급자를 적지 않은 항목은 `gateway`의 키다. 없으면 뜨지 않는다 | `k2:<base64>` |
| `catalog` | `SPRING_DATASOURCE_URL`, `..._USERNAME`, `..._PASSWORD` | `auth`와 같은 뜻. 데이터베이스는 따로 둔다 | `jdbc:mysql://localhost:3306/catalog` |
| `catalog` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. `발급자:키 식별자:비밀 값`을 쉼표로 잇는다. `gateway`의 요청을 받지 않아서 발급자가 없는 항목은 받지 않는다. 없으면 뜨지 않는다. `store`와 `order`가 조회할 때 쓰는 키를 `store:`, `order:`로 적는다. `studio`는 출시를 Kafka로 넘겨서 키가 없다 | `store:k5:<base64>,order:k6:<base64>` |
| `catalog` | `CATALOG_OUTBOX_INTERVAL`, `CATALOG_OUTBOX_ENABLED` | outbox relay의 간격(기본 `1s`)과 주기 실행 여부(기본 `true`) | `1s`, `true` |
| `store` | `SPRING_DATASOURCE_URL`, `..._USERNAME`, `..._PASSWORD` | `auth`와 같은 뜻. 데이터베이스는 따로 둔다 | `jdbc:mysql://localhost:3306/store` |
| `store` | `CATALOG_URL` | `catalog`의 주소. 없으면 뜨지 않는다 | `http://localhost:8094` |
| `store` | `CATALOG_INTERNAL_TOKEN_KID`, `CATALOG_INTERNAL_TOKEN_KEY` | `catalog`를 조회할 때 내부 토큰에 서명하는 키. `catalog`의 `INTERNAL_TOKEN_KEYS`에 `store:`로 적힌 짝과 같아야 한다. 없으면 뜨지 않는다 | `k5`, `<base64>` |
| `store` | `STORE_SYNC_INTERVAL`, `STORE_SYNC_ENABLED` | 동기화 간격(기본 `10s`)과 주기 동기화 여부(기본 `true`) | `10s`, `true` |
| `order` | `SPRING_DATASOURCE_URL`, `..._USERNAME`, `..._PASSWORD` | `auth`와 같은 뜻. 데이터베이스는 따로 둔다 | `jdbc:mysql://localhost:3306/orders` |
| `order` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. 발급자를 적지 않은 항목은 `gateway`의 키다. `payment`가 결제용 내부 API를 호출할 때 쓰는 키는 `payment:`로 적는다. 없으면 뜨지 않는다 | `k7:<base64>,payment:k8:<base64>` |
| `order` | `CATALOG_URL` | `catalog`의 주소. 없으면 뜨지 않는다 | `http://localhost:8094` |
| `order` | `CATALOG_INTERNAL_TOKEN_KID`, `CATALOG_INTERNAL_TOKEN_KEY` | `catalog`에서 상품을 읽을 때 내부 토큰에 서명하는 키. `catalog`의 `INTERNAL_TOKEN_KEYS`에 `order:`로 적힌 짝과 같아야 한다. 없으면 뜨지 않는다 | `k6`, `<base64>` |
| `catalog`, `license`, `order`, `payment`, `review`, `studio` | `KAFKA_BOOTSTRAP_SERVERS` | Kafka broker의 주소(기본 `localhost:9092`) | `localhost:9092` |
| `order` | `ORDER_EXPIRY_INTERVAL`, `ORDER_EXPIRY_ENABLED` | 만료 처리 간격(기본 `1m`)과 주기 만료 처리 여부(기본 `true`) | `1m`, `true` |
| `order` | `ORDER_OUTBOX_INTERVAL`, `ORDER_OUTBOX_ENABLED` | outbox relay의 간격(기본 `1s`)과 주기 실행 여부(기본 `true`) | `1s`, `true` |
| `payment` | `SPRING_DATASOURCE_URL`, `..._USERNAME`, `..._PASSWORD` | `auth`와 같은 뜻. 데이터베이스는 따로 둔다 | `jdbc:mysql://localhost:3306/payment` |
| `payment` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. 발급자를 적지 않은 항목은 `gateway`의 키다. 없으면 뜨지 않는다 | `k9:<base64>` |
| `payment` | `ORDER_URL` | `order`의 주소. 없으면 뜨지 않는다 | `http://localhost:8096` |
| `payment` | `ORDER_INTERNAL_TOKEN_KID`, `ORDER_INTERNAL_TOKEN_KEY` | `order`의 결제용 내부 API를 호출할 때 내부 토큰에 서명하는 키. `order`의 `INTERNAL_TOKEN_KEYS`에 `payment:`로 적힌 짝과 같아야 한다. 없으면 뜨지 않는다 | `k8`, `<base64>` |
| `payment` | `PAYMENT_OUTBOX_INTERVAL`, `PAYMENT_OUTBOX_ENABLED` | outbox relay의 간격(기본 `1s`)과 주기 실행 여부(기본 `true`) | `1s`, `true` |
| `payment` | `PAYMENT_STALE_INTERVAL`, `PAYMENT_STALE_AFTER`, `PAYMENT_STALE_ENABLED` | 오래된 `PROCESSING` 결제를 취소하는 간격(기본 `1m`), 취소하는 기준 시간(기본 `5m`), 주기 실행 여부(기본 `true`) | `1m`, `5m`, `true` |
| `license` | `SPRING_DATASOURCE_URL`, `..._USERNAME`, `..._PASSWORD` | `auth`와 같은 뜻. 데이터베이스는 따로 둔다 | `jdbc:mysql://localhost:3306/license` |
| `license` | `INTERNAL_TOKEN_KEYS` | 내부 토큰을 확인하는 키. 발급자를 적지 않은 항목은 `gateway`의 키다. 없으면 뜨지 않는다. `gateway`의 route는 아직 없다([#531][issue-531]) | `k10:<base64>` |
| `review` | `REVIEW_OUTBOX_INTERVAL`, `REVIEW_OUTBOX_ENABLED` | outbox relay의 간격(기본 `1s`)과 주기 실행 여부(기본 `true`) | `1s`, `true` |
| `gateway` | `STUDIO_URL` | `studio`의 주소 | `http://localhost:8092` |
| `gateway` | `STUDIO_INTERNAL_TOKEN_KID`, `STUDIO_INTERNAL_TOKEN_KEY` | `studio`에게 보낼 내부 토큰에 서명하는 키 | `k1`, `<base64>` |
| `gateway` | `REVIEW_URL` | `review`의 주소. 없으면 뜨지 않는다 | `http://localhost:8093` |
| `gateway` | `REVIEW_INTERNAL_TOKEN_KID`, `REVIEW_INTERNAL_TOKEN_KEY` | `review`에게 보낼 내부 토큰에 서명하는 키. `review`의 `INTERNAL_TOKEN_KEYS`에 발급자 없이 적힌 짝과 같아야 한다 | `k3`, `<base64>` |
| `gateway` | `STORE_URL` | `store`의 주소. 없으면 뜨지 않는다. 익명 조회라 서명 키는 없다 | `http://localhost:8095` |
| `gateway` | `ORDER_URL` | `order`의 주소. 없으면 뜨지 않는다 | `http://localhost:8096` |
| `gateway` | `ORDER_INTERNAL_TOKEN_KID`, `ORDER_INTERNAL_TOKEN_KEY` | `order`에게 보낼 내부 토큰에 서명하는 키. `order`의 `INTERNAL_TOKEN_KEYS`에 발급자 없이 적힌 짝과 같아야 한다 | `k7`, `<base64>` |
| `gateway` | `PAYMENT_URL` | `payment`의 주소. 없으면 뜨지 않는다 | `http://localhost:8097` |
| `gateway` | `PAYMENT_INTERNAL_TOKEN_KID`, `PAYMENT_INTERNAL_TOKEN_KEY` | `payment`에게 보낼 내부 토큰에 서명하는 키. `payment`의 `INTERNAL_TOKEN_KEYS`에 발급자 없이 적힌 짝과 같아야 한다 | `k9`, `<base64>` |

비밀 값은 32바이트 이상의 무작위 값을 base64로 적은 것이다. `gateway`의 키 식별자와 비밀 값이 받는 서비스의 `INTERNAL_TOKEN_KEYS`에 같은 짝으로 들어 있어야 한다. 키는 서비스마다 다르게 둔다.

```bash
AUTH_KEY=$(openssl rand -base64 32)
STUDIO_KEY=$(openssl rand -base64 32)
REVIEW_KEY=$(openssl rand -base64 32)          # gateway가 review에 넘길 때 쓰는 키
STORE_CATALOG_KEY=$(openssl rand -base64 32)   # store가 catalog를 조회할 때 쓰는 키
ORDER_CATALOG_KEY=$(openssl rand -base64 32)   # order가 catalog에서 상품을 읽을 때 쓰는 키
ORDER_KEY=$(openssl rand -base64 32)           # gateway가 order에 넘길 때 쓰는 키
PAYMENT_ORDER_KEY=$(openssl rand -base64 32)   # payment가 order의 결제용 내부 API를 호출할 때 쓰는 키
PAYMENT_KEY=$(openssl rand -base64 32)         # gateway가 payment에 넘길 때 쓰는 키

# 터미널 1
cd auth && INTERNAL_TOKEN_KEYS="k1:$AUTH_KEY" ./gradlew bootRun      # auth의 DB 환경 변수도 함께 준다
# 터미널 2
cd studio && INTERNAL_TOKEN_KEYS="k1:$STUDIO_KEY" ./gradlew bootRun  # studio의 DB 환경 변수도 함께 준다
# 터미널 3
cd review && INTERNAL_TOKEN_KEYS="k3:$REVIEW_KEY" ./gradlew bootRun  # review의 DB 환경 변수도 함께 준다
# 터미널 4
cd catalog && INTERNAL_TOKEN_KEYS="store:k5:$STORE_CATALOG_KEY,order:k6:$ORDER_CATALOG_KEY" ./gradlew bootRun  # catalog의 DB 환경 변수도 함께 준다
# 터미널 5
cd store && CATALOG_URL=http://localhost:8094 CATALOG_INTERNAL_TOKEN_KID=k5 CATALOG_INTERNAL_TOKEN_KEY="$STORE_CATALOG_KEY" \
  ./gradlew bootRun  # store의 DB 환경 변수도 함께 준다
# 터미널 6
cd order && INTERNAL_TOKEN_KEYS="k7:$ORDER_KEY,payment:k8:$PAYMENT_ORDER_KEY" CATALOG_URL=http://localhost:8094 CATALOG_INTERNAL_TOKEN_KID=k6 \
  CATALOG_INTERNAL_TOKEN_KEY="$ORDER_CATALOG_KEY" ./gradlew bootRun  # order의 DB 환경 변수도 함께 준다
# 터미널 7
cd payment && INTERNAL_TOKEN_KEYS="k9:$PAYMENT_KEY" ORDER_URL=http://localhost:8096 ORDER_INTERNAL_TOKEN_KID=k8 \
  ORDER_INTERNAL_TOKEN_KEY="$PAYMENT_ORDER_KEY" ./gradlew bootRun  # payment의 DB 환경 변수도 함께 준다
# 터미널 8
cd gateway && AUTH_URL=http://localhost:8091 AUTH_INTERNAL_TOKEN_KID=k1 AUTH_INTERNAL_TOKEN_KEY="$AUTH_KEY" \
  STUDIO_URL=http://localhost:8092 STUDIO_INTERNAL_TOKEN_KID=k1 STUDIO_INTERNAL_TOKEN_KEY="$STUDIO_KEY" \
  REVIEW_URL=http://localhost:8093 REVIEW_INTERNAL_TOKEN_KID=k3 REVIEW_INTERNAL_TOKEN_KEY="$REVIEW_KEY" \
  STORE_URL=http://localhost:8095 \
  ORDER_URL=http://localhost:8096 ORDER_INTERNAL_TOKEN_KID=k7 ORDER_INTERNAL_TOKEN_KEY="$ORDER_KEY" \
  PAYMENT_URL=http://localhost:8097 PAYMENT_INTERNAL_TOKEN_KID=k9 PAYMENT_INTERNAL_TOKEN_KEY="$PAYMENT_KEY" ./gradlew bootRun

# 요청은 게이트웨이(8080)로 보낸다
curl localhost:8080/actuator/health
curl -i localhost:8080/accounts -H 'Content-Type: application/json' \
  -d '{"loginId":"user_01","type":"MEMBER","email":"user@example.com","password":"password-1234"}'
curl -i localhost:8080/login -H 'Content-Type: application/json' \
  -d '{"loginId":"user_01","password":"password-1234"}'
curl -i localhost:8080/accounts/me -H 'Authorization: Bearer <로그인에서 받은 accessToken>'

# studio는 CREATOR 계정의 토큰으로 부른다
curl -i localhost:8080/projects -H 'Authorization: Bearer <accessToken>' -H 'Content-Type: application/json' \
  -d '{"productCode":"my-game","title":"내 게임"}'

# store의 조회는 토큰 없이 부른다
curl -i 'localhost:8080/products?q=game&genres=RPG&sort=PRICE_ASC'
curl -i localhost:8080/products/my-game
curl -i localhost:8080/genres

# order는 MEMBER 계정의 토큰으로 호출한다. contentVersion과 amount는 상품 조회의 값이다
curl -i localhost:8080/orders -H 'Authorization: Bearer <accessToken>' -H 'Content-Type: application/json' \
  -d '{"requestId":"0b0e7c0e-6f0a-4a57-9d55-0f3f3a3c1a11","productCode":"my-game","contentVersion":1,"amount":12000}'
curl -i localhost:8080/orders -H 'Authorization: Bearer <accessToken>'

# payment도 MEMBER 계정의 토큰으로 호출한다. 충전한 뒤 주문 생성에서 받은 id로 결제한다
curl -i localhost:8080/wallet/charges -H 'Authorization: Bearer <accessToken>' -H 'Content-Type: application/json' \
  -d '{"requestId":"5c1d2e3f-0a1b-4c2d-8e3f-4a5b6c7d8e9f","amount":20000}'
curl -i localhost:8080/wallet -H 'Authorization: Bearer <accessToken>'
curl -i localhost:8080/payments -H 'Authorization: Bearer <accessToken>' -H 'Content-Type: application/json' \
  -d '{"orderId":"<주문 생성에서 받은 id>"}'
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
| `POST /projects`, `GET /projects`, `GET /projects/{id}` | `studio` | 필요 |
| `PUT /projects/{id}/store-page` | `studio` | 필요 |
| `POST /projects/{id}/builds` | `studio` | 필요 |
| `POST /projects/{id}/review-requests` | `studio` | 필요 |
| `POST /projects/{id}/release-requests`, `GET /projects/{id}/release-requests/{releaseRequestId}` | `studio` | 필요 |
| `GET /reviews`, `GET /reviews/{id}` | `review` | 필요 |
| `POST /reviews/{id}/approval`, `POST /reviews/{id}/rejection` | `review` | 필요 |
| `GET /products`, `GET /products/{productCode}` | `store` | 필요 없음 |
| `GET /genres` | `store` | 필요 없음 |

로그인이 필요 없는 경로에는 내부 토큰을 싣지 않는다. 토큰을 함께 보내도 검사하지 않고 뒤로 넘기지 않는다. `store`의 경로는 [#369][issue-369]에서 열었다.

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
- 네 개의 레이어("코드 규칙")를 적용하지 않는다. DB도 업무 흐름도 없어서 Business와 Data Access에 들어갈 것이 없다. 패키지는 하는 일로 나눈다(`routing`, `authn`, `error`). 다른 서비스를 부르는 호출을 인터페이스로 분리하는 규칙은 따른다(`TokenIntrospector`). `domain`, `storage` 패키지가 없어서 interface와 구현(`AuthTokenIntrospector`)은 같은 패키지 `authn`에 둔다([#482][issue-482]).

(근거: [#9][issue-9])

## auth

| 요청 | 성공 | 실패 |
|---|---|---|
| `POST /accounts` 가입. 로그인 아이디, 타입, 이메일, 비밀번호를 받는다 | `201`과 계정 id | 입력이 규칙에 맞지 않으면 `400`, 이미 쓰이는 아이디이거나 같은 타입으로 이미 가입된 이메일이면 `409` |
| `POST /login` 로그인. 로그인 아이디와 비밀번호를 받는다 | `200`과 액세스 토큰, 유효 시간(초) | 아이디가 없거나 비밀번호가 틀리면 `401`. 둘을 구분하지 않는다 |
| `GET /accounts/me` 내 계정 | `200`과 계정 id, 로그인 아이디, 타입, 이메일 | 내부 토큰이 없거나 확인에 실패하면 `401` |
| `POST /tokens/introspect` 토큰 검사 | 항상 `200`. 유효하면 `active: true`와 계정 id, 계정 타입, 만료 시각. 아니면 `active: false` | |

오류 코드의 목록은 `auth`의 `api/ErrorCode.kt`에 있다.

- 계정에는 타입이 하나 있고 바꿀 수 없다. 가입할 때는 `MEMBER`(구매자)와 `CREATOR`(창작자) 중에서 고른다. 둘을 겸하려면 계정을 둘 만든다.
- `REVIEWER`(심사자) 타입도 있지만 가입으로는 고를 수 없다. 가입 요청에 적으면 없는 타입과 똑같이 `400`이다. 심사자 계정은 `auth`가 기동할 때 환경 변수(`REVIEWER_LOGIN_ID`, `REVIEWER_EMAIL`, `REVIEWER_PASSWORD`)에 적힌 값으로 만든다. 값의 규칙은 가입과 같다. 이미 있는 아이디면 그대로 두고 비밀번호도 바꾸지 않는다. 저장이 겹치면 유일 제약이 하나만 통과시키고, 늦은 쪽은 그 위반을 받아 있는 계정을 읽는다. 그래서 인스턴스 둘이 동시에 처음 기동해도 하나만 만들고 둘 다 뜬다([#465][issue-465], [#523][issue-523]). 그 아이디를 다른 타입의 계정이 쓰고 있으면 뜨지 않는다([#326][issue-326]). 운영자 타입은 없다.
- 로그인 아이디는 사람이 로그인할 때 치는 값이다. 영문 소문자, 숫자, 밑줄로 4~20자이고 전체에서 유일하다. 대문자로 보내면 소문자로 바꿔 저장한다.
- 이메일은 로그인에 쓰지 않는다. 같은 타입 안에서만 유일해서, 한 이메일로 구매자 계정과 창작자 계정을 따로 가질 수 있다. 이메일이 본인 것인지 확인하는 절차는 아직 없다.
- 비밀번호는 12자 이상이고 UTF-8로 72바이트 이하다. 하한은 원본과 같고, 상한은 BCrypt가 앞 72바이트만 쓰기 때문이다.
- 계정 id는 `usr_` 뒤에 무작위 16진수 32자가 붙은 문자열이다. 가입할 때 한 번 정하고 바꾸지 않는다. 다른 서비스는 이 값으로 계정을 가리킨다. 식별자는 이것 하나다.
- 액세스 토큰은 뜻이 없는 무작위 값이고 한 시간 동안 유효하다. DB에는 해시만 저장한다.
- 토큰 갱신과 로그아웃은 아직 없다.
- `POST /tokens/introspect`는 게이트웨이만 부르는 API다. 밖에 열지 않는다. 없는 토큰과 만료된 토큰을 구분하지 않는다.
- `GET /accounts/me`는 액세스 토큰을 직접 받지 않는다. 게이트웨이가 액세스 토큰을 검사한 뒤 서명해 넘기는 내부 토큰(`X-Internal-Token` 헤더)에서 계정을 읽는다.
- 로그인 시도 횟수를 제한하지 않는다. 무차별 대입을 막는 장치가 아직 없다.

(근거: [#7][issue-7], [#9][issue-9], [esd-platform #306][issue-306], [esd-platform #324][issue-324])

## studio

창작자가 프로젝트(게임)를 만들고, 스토어 페이지와 빌드를 준비해 심사를 요청한다. 모든 요청은 `CREATOR` 계정의 내부 토큰이 있어야 한다.

| 요청 | 성공 | 실패 |
|---|---|---|
| `POST /projects` 프로젝트 만들기. 상품 코드와 제목을 받는다 | `201`과 프로젝트 | 입력이 규칙에 맞지 않으면 `400`, 이미 쓰이는 상품 코드면 `409` |
| `GET /projects?page=&size=` 내 프로젝트 목록 | `200`과 한 쪽(최근에 만든 순), 전체 수 | `page`, `size`가 범위 밖이면 `400` |
| `GET /projects/{id}` 내 프로젝트 | `200`과 프로젝트, 현재 빌드, 최근 심사 요청, 최근 출시 요청 | |
| `PUT /projects/{id}/store-page` 스토어 페이지를 통째로 바꾼다. 내가 본 `contentVersion`을 함께 보낸다 | `200`과 프로젝트 | 입력이 규칙에 맞지 않으면 `400`, 버전이 다르면 `409` |
| `POST /projects/{id}/builds` 빌드 기록 더하기. 버전, 파일 이름, 크기, 체크섬을 받는다 | `201`과 프로젝트 | 입력이 규칙에 맞지 않으면 `400`, 이미 있는 빌드 버전이면 `409` |
| `POST /projects/{id}/review-requests` 심사 요청. 내가 본 `contentVersion`을 보낸다 | 새로 만들면 `201`, 같은 내용의 요청이 이미 있으면 그것과 `200` | 버전이 다르거나, 준비가 덜 됐거나, 이전 내용의 심사가 진행 중이면 `409` |
| `POST /projects/{id}/release-requests` 출시 요청. 내가 본 `contentVersion`을 보낸다 | 새로 만들면 `201`, 그 버전에 `FAILED`가 아닌 출시 요청이 이미 있으면 그 요청과 `200`. 둘 다 출시 요청(`id`, `status`, `contentVersion`, `reviewRequestId`, `createdAt`, `releasedAt`)을 답한다. 새 요청의 `status`는 항상 `REQUESTED`다. 전달 결과(`COMPLETED`, `FAILED`)는 아래의 출시 요청 조회로 확인한다 | 버전이 다르거나(`STUDIO-013`) 그 버전이 승인되지 않았으면(`STUDIO-023`) `409` |
| `GET /projects/{id}/release-requests/{releaseRequestId}` 출시 요청 하나. 출시의 상태(`REQUESTED`, `COMPLETED`, `FAILED`)를 확인한다 | `200`과 출시 요청 | 없는 출시 요청(id 모양이 틀렸거나 다른 프로젝트의 것 포함)이면 `404`(`STUDIO-025`) |

모든 요청에 공통으로, 내부 토큰이 없거나 확인에 실패하면 `401`, `CREATOR` 계정이 아니면 `403`, 없는 프로젝트면 `404`, 남의 프로젝트면 `403`이다. 오류 코드의 목록은 `studio`의 `api/ErrorCode.kt`에 있다.

- 프로젝트 id는 `prj_` 뒤에 무작위 16진수 32자가 붙은 문자열이다. 상품 코드는 사람이 읽는 코드로, 전체에서 유일하고 바꿀 수 없다.
- 소유자는 만든 계정이다. 소유자만 읽고 고친다. 계정 타입은 내부 토큰의 `account_type`에서 읽는다. `studio`는 `auth`를 부르지 않는다.
- `contentVersion`은 내용(스토어 페이지, 현재 빌드)이 바뀔 때마다 1씩 오른다. 수정과 심사 요청은 "내가 본 버전"을 함께 보내고, 그 사이에 내용이 바뀌었으면 덮어쓰지 않고 `409`로 거절한다. 같은 내용으로 다시 저장하면 버전이 오르지 않는다.
- 스토어 페이지: 제목 1~200자, 짧은 소개 500자 이하, 본문 100000자 이하, 가격은 0 이상의 정수(원), 썸네일과 영상은 http 또는 https 주소, 장르는 10개 코드(`domain/Genre.kt`) 중 중복 없이 최대 3개다. 소개, 본문, 썸네일, 장르는 비운 채로 저장할 수 있다.
- 빌드는 기록만 받는다. 파일 자체를 올리는 일은 아직 없고, 크기와 체크섬은 창작자가 적은 값이다. 실제 파일과 맞는지는 확인하지 못한다. 썸네일도 주소 문자열만 받는다.
- 심사를 요청하려면 제목, 짧은 소개, 본문, 썸네일, 빌드, 장르 1개 이상이 있어야 한다. 요청 시점의 내용은 스냅샷(JSON)으로 저장되어, 그 뒤에 프로젝트를 고쳐도 심사 대상은 바뀌지 않는다.
- 프로젝트 하나에 진행 중인(`REQUESTED`) 심사 요청은 하나뿐이다. 진행 중에 내용을 고치면 새로 요청하지 못한다. 철회는 아직 없다.
- 심사 결과는 Kafka로 받는다([#321][issue-321], [#448][issue-448]). topic `review.review-decided`를 group `studio`로 읽어(`ReviewResultConsumer`, consume = 받아서 처리하다) 심사 요청에 적는다. `POST /internal/review-results`는 없어졌다. 같은 결과가 다시 와도 처음 것이 그대로다. 받아들일 수 없는 결과(없는 요청, 틀린 값, 이미 다른 결과가 남은 요청)는 error 로그를 남기고 넘기며, 이때 답하던 `STUDIO-020`~`STUDIO-022`는 쓰지 않는다. 본문은 심사 요청 id, `status`(`APPROVED` 또는 `REJECTED`), `decidedAt`, `rejectionReason`(반려에만)이다. 결과가 적히면 그 요청은 진행 중이 아니라서, 내용을 고쳐 다시 요청할 수 있다. 창작자는 프로젝트를 읽을 때 `reviewRequest`의 `status`, `decidedAt`, `rejectionReason`으로 결과를 본다.
- 결과는 한 번만 적힌다. 같은 결과를 다시 받으면 처음 것을 그대로 둔 채 `200`, 다른 결과면 `409`, 없는 요청이면 `404`, 값이 틀리면 `400`이다. `review`가 아닌 서비스나 계정이 부르면 `403`이다. 게이트웨이는 `/internal/`을 밖으로 넘기지 않는다.
- 새 심사 요청의 전달은 outbox와 Kafka다([#409][issue-409], [#449][issue-449]). 요청과 같은 transaction에 table `outbox`의 한 행을 넣고, 커밋한 직후 topic `studio.review-requested`에 한 번 발행한다(key는 프로젝트 id). 실패하면 relay(scheduler)가 `STUDIO_OUTBOX_INTERVAL`(기본 1초)마다 다시 발행한다. `review`가 그 topic을 읽는다. 그래서 broker나 `review`가 꺼져 있어도 요청은 저장되고 응답은 `201`이다. `studio`는 이제 `review`를 HTTP로 호출하지 않아 `REVIEW_URL`, `REVIEW_INTERNAL_TOKEN_*`가 없다. 이전의 `502`(`STUDIO-019`)는 없어졌다.
  - 프로젝트 행의 잠금을 쥔 채 `review`를 호출하지 않는다. `review`만 심사를 갖고 `studio`에는 요청이 없는 경우도 생기지 않는다.
  - outbox의 key는 프로젝트 id다. 같은 프로젝트의 행은 넣은 순서대로 전달한다. payload는 요청 id, 요청 시각, 저장한 것과 같은 스냅샷이다.
  - 같은 내용으로 다시 요청하면 `200`이고 outbox에 더 넣지 않는다. 앞의 전달이 실패해 남아 있어도 이때 다시 전달하지 않는다. relay가 전달한다([#415][issue-415]).
  - 연결 실패, timeout, `5xx`는 1초부터 두 배씩(최대 5분) 간격을 늘려 다시 시도한다.
  - `review`가 받을 수 없는 심사 요청이면 거절이 topic `review.review-request-rejected`로 되돌아온다. `studio`가 읽어(`ReviewRequestRejectedConsumer`) 그 심사 요청을 `FAILED`로 바꾼다([#420][issue-420], [#449][issue-449]). HTTP일 때 `4xx` 응답으로 하던 일이다. 심사 요청의 응답은 이 결과를 싣지 않고 `REQUESTED`로 답하며, 창작자는 프로젝트 조회로 상태를 본다. `FAILED`는 진행 중이 아니라서 창작자는 같은 내용으로 다시 요청할 수 있고, 그때 새 심사 요청(새 id)이 생긴다. `FAILED`에는 심사 결과가 없다.
  - 전달이 끝나기 전에는 `studio`에는 요청이 있고 `review`의 대기 목록에는 없다.
  - outbox와 relay는 `libs/outbox`를 쓴다([공유 library](#공유-library)). `studio`에는 종류와 payload를 정하는 `OutboxAppender`(`domain`)와 topic을 고르는 `KafkaOutboxSender`(`storage`)만 있다.
- 출시 요청([#323][issue-323]): 지금 `contentVersion`이 `APPROVED`인 심사 요청이 있어야 한다. 그 심사 요청의 스냅샷을 그대로 `catalog`에 넘긴다. 승인 뒤 내용을 고쳤으면 버전이 올라 다시 심사받아야 한다.
- 출시 요청의 전달은 outbox와 Kafka다([#410][issue-410], [#450][issue-450]). 출시 요청을 `REQUESTED`로 저장하면서 같은 transaction에 outbox 행을 넣고, 커밋한 직후 topic `studio.release-requested`에 한 번 발행한다. 실패하면 relay가 다시 발행한다. `catalog`가 그 topic을 읽는다. `studio`는 이제 다른 서비스를 HTTP로 호출하지 않아 `CATALOG_URL`, `CATALOG_INTERNAL_TOKEN_*`가 없다. 이전의 `502`(`STUDIO-024`)는 없어졌다.
  - 상태는 `REQUESTED`, `COMPLETED`, `FAILED`다. `REQUESTED`에서 한 번만 바뀐다.
  - 결과는 `catalog`가 발행하는 이벤트로 되돌아온다. HTTP일 때 응답으로 하던 일이다.
    - 완료(topic `catalog.release-completed`): `ReleaseCompletedConsumer`가 읽고 `CompleteReleaseRequest`가 `COMPLETED`로 바꾸며 `releasedAt`을 적는다. `releasedAt`은 `catalog`가 출시를 저장한 시각이다.
    - 거절(topic `catalog.release-rejected`): `ReleaseRejectedConsumer`가 읽고 `FailReleaseRequest`가 `FAILED`로 바꾼다. 값이 틀렸거나 다른 프로젝트가 쓰는 상품 코드일 때다. 이유(`reason`)는 저장하지 않는다.
  - 같은 결과가 다시 와도, 이미 끝난 요청에 다른 결과가 와도 처음 것을 그대로 둔다. 없는 출시 요청의 결과는 넘긴다.
  - 응답은 출시 결과를 싣지 않는다. 출시 요청과 심사 요청 모두 transaction에서 저장한 상태로 답하므로 새 요청은 항상 `REQUESTED`다. 창작자는 출시 요청 조회로 결과를 본다.
  - outbox의 key는 프로젝트 id고 payload는 발행하는 본문 그대로다(출시 요청 id와 승인된 심사 요청의 스냅샷). 같은 프로젝트의 출시 요청은 넣은 순서대로 발행된다.
  - 재발행은 같은 출시 요청 id로 가므로 `catalog`에 이력이 중복되지 않는다.
  - 결과가 오기 전에는 `studio`의 출시 요청은 `REQUESTED`다. `catalog`가 꺼져 있으면 그대로 남고, `catalog`가 뜨면 topic에 쌓인 요청을 읽는다.
- 멱등 키는 (프로젝트, `contentVersion`)이다. 그 버전에 `REQUESTED`나 `COMPLETED`인 출시 요청이 있으면 새로 만들지 않고 저장된 요청을 답한다. `REQUESTED`여도 이때 다시 전달하지 않고 relay에 맡긴다([#415][issue-415]). `FAILED`는 이 확인에서 빼므로, `catalog`가 거절한 버전은 같은 버전으로 다시 요청하면 새 출시 요청(새 id)이 생긴다(`201`). 거절된 요청은 `FAILED`로 남는다. 버전마다 `FAILED`가 아닌 요청은 하나다(partial unique index).
- `gateway`가 출시 요청과 출시 요청 조회를 `studio`로 라우팅한다([#357][issue-357], [#410][issue-410]). `catalog`로 가는 라우팅은 없다.
- 수정, 빌드 등록, 심사 요청, 출시 요청은 프로젝트 행을 잠그고 한다. 같은 프로젝트에 동시에 들어온 요청은 차례로 처리된다.

(근거: [esd-platform #308][issue-308], [#401][issue-401], [#409][issue-409], [#410][issue-410])

## review

심사자가 창작자의 심사 요청을 보고 승인하거나 반려한다. 지금은 `studio`가 넘기는 심사 요청을 받아 저장하고, 심사자가 대기 중인 심사를 보고 판정하면 그 결과를 `studio`에 알린다.

| 요청 | 부르는 쪽 | 성공 | 실패 |
|---|---|---|---|
| `GET /reviews?page=0&size=20` 대기 중인 심사의 목록. 먼저 요청한 것부터다 | 심사자(`REVIEWER`) | `200`과 `items`, `page`, `size`, `total` | `page`가 0~10000, `size`가 1~100을 벗어나면 `400` |
| `GET /reviews/{id}` 심사 하나. 스냅샷을 포함한다 | 심사자(`REVIEWER`) | `200`과 심사 | 없는 심사(id 모양이 틀린 경우 포함)면 `404` |
| `POST /reviews/{id}/approval` 승인. 본문을 받지 않는다 | 심사자(`REVIEWER`) | `200`과 심사 | 없는 심사면 `404`, 이미 반려된 심사면 `409` |
| `POST /reviews/{id}/rejection` 반려. `reason`(1~2000자)을 받는다 | 심사자(`REVIEWER`) | `200`과 심사 | 사유가 없거나 길면 `400`, 없는 심사면 `404`, 이미 승인된 심사면 `409` |

심사자의 경로에 공통으로, 내부 토큰이 없거나 확인에 실패하면 `401`, `REVIEWER` 계정이 아니면(다른 서비스 포함) `403`이다.

- 심사의 id는 `studio`가 만든 심사 요청 id(`rvw_`)를 그대로 쓴다. 두 서비스가 같은 값으로 같은 심사를 가리킨다.
- 같은 요청을 다시 받아도 심사는 하나다. 다시 받은 내용이 처음과 달라도 처음 저장한 것을 그대로 둔다. 동시에 와도 하나만 저장한다. 중복은 접수 기록(`review_receipt`)의 "없으면 넣기"가 막고, 심사는 그 id를 차지한 처리만 저장한다.
- 스냅샷은 받은 그대로 JSON으로 저장한다. 목록에서 쓸 값(프로젝트 id, 상품 코드, 소유자, 버전, 제목)만 컬럼으로 꺼내 둔다.
- 심사자는 누구나 모든 심사를 본다. 담당자를 나누지 않는다. 목록은 `REQUESTED`인 것만 싣고, 스냅샷은 싣지 않는다(DB에서도 읽지 않는다)([#332][issue-332]).
- 판정은 한 번이다. `REQUESTED`에서 `APPROVED`나 `REJECTED`로 바뀌고, 누가 언제 했는지와 반려 사유가 남는다. 확정된 판정은 바꿀 수 없다. 같은 판정을 다시 보내면 처음 것(사람, 시각, 사유)을 그대로 둔 채 `200`으로 답한다([#333][issue-333]).
- 두 심사자가 동시에 판정해도 하나만 남는다. "판정 전일 때만 적는다"를 DB의 한 문장(`update ... where status = 'REQUESTED'`)으로 한다.
- 심사 요청은 Kafka로 받는다([#449][issue-449]). topic `studio.review-requested`를 group `review`로 읽어(`ReviewRequestConsumer`) 심사로 저장한다. 같은 요청이 다시 와도 심사는 하나고 처음 것이 그대로다. `POST /internal/review-requests`는 없어졌고 `REVIEW-003`은 쓰지 않는다. 받을 수 없는 요청(빠진 필드, 틀린 값, `snapshot` 안의 틀린 type, [#466][issue-466])은 저장하지 않고 거절을 outbox로 topic `review.review-request-rejected`에 발행한다(key는 심사 요청 id, 본문은 `reviewRequestId`, `rejectedAt`). 심사 요청 id를 읽을 수 없으면 알릴 대상이 없어 error 로그만 남기고, 이미 심사로 저장된 id면 거절하지 않는다.
  - 심사 요청 id마다 결론은 하나다([#474][issue-474]). 처음에 심사로 저장했는지 거절했는지를 table `review_receipt`(receipt = 접수 기록)에 남기고, 그 id를 먼저 넣은 처리만 저장이나 거절을 한다. 거절한 id로 고친 요청이 다시 와도 심사로 저장하지 않는다. `studio`가 그 요청을 이미 `FAILED`로 끝냈기 때문이다. 고친 요청은 새 id로 온다. 거절도 id마다 한 번만 발행한다.
- 판정 결과의 전달은 outbox와 Kafka다([#408][issue-408], [#448][issue-448]). 판정과 같은 transaction에 table `outbox`의 한 행을 넣고, 커밋한 직후 topic `review.review-decided`에 한 번 발행한다(key는 심사 요청 id). 실패하면 relay(scheduler)가 `REVIEW_OUTBOX_INTERVAL`(기본 1초)마다 다시 발행한다. `studio`가 그 topic을 읽는다. 그래서 broker나 `studio`가 꺼져 있어도 판정은 저장되고 응답은 `200`이다. `review`는 이제 `studio`를 HTTP로 호출하지 않아 `STUDIO_URL`, `STUDIO_INTERNAL_TOKEN_*`가 없다. 이전의 `502`(`REVIEW-008`)는 없어졌다.
  - 심사 행의 잠금을 쥔 채 `studio`를 호출하지 않는다. `studio`만 결과를 갖고 `review`에는 판정이 없는 경우도 생기지 않는다.
  - outbox의 key는 심사 요청 id다. 판정은 심사마다 한 번이라 key마다 행이 하나다. 이미 같은 판정이 있어 그대로 답하는 `200`에서는 행을 넣지 않는다.
  - broker에 닿지 못하거나 timeout이면 1초부터 두 배씩(최대 5분) 간격을 늘려 다시 발행한다. 발행될 때까지 계속한다. Kafka에는 받는 쪽의 거절이 없어서 다시 발행하지 않는 실패는 없고, HTTP 때 `4xx`를 적던 `failed_at`, `failed_status`는 없앴다([#457][issue-457]).
  - 전달이 끝나기 전에는 `review`는 판정됨, `studio`는 진행 중으로 잠시 다르다.
  - outbox와 relay는 `payment`와 함께 `libs/outbox`를 쓴다([공유 library](#공유-library)). `review`에는 종류와 payload를 정하는 `OutboxAppender`(`domain`)와 topic을 고르는 `KafkaOutboxSender`(`storage`)만 있다.
- 심사자는 `auth`가 기동할 때 만든 계정으로 로그인해 게이트웨이로 이 경로를 쓴다([#335][issue-335]). 창작자나 일반 회원의 토큰으로 부르면 게이트웨이는 넘기고 `review`가 `403`으로 답한다.
- `review`는 부르는 쪽을 둘 받는다. `studio`의 토큰은 `/internal/`만, `gateway`가 넘긴 계정의 토큰은 계정 타입에 따라 `/reviews`만 쓴다. 어느 쪽인지는 토큰의 `iss`와 키의 주인으로 가리고, 경로 규칙은 `api/SecurityConfiguration.kt`에 있다.
- 내용의 규칙(제목 길이, 장르 등)은 `studio`가 확인한 것을 믿는다. `review`는 열쇠로 쓰는 값의 모양만 본다.
- `review`는 `studio`의 DB를 읽지 않고, 프로젝트를 가리키는 외래 키도 없다.
- 오류 코드의 목록은 `review`의 `api/ErrorCode.kt`에 있다.

(근거: [#324][issue-324], [#330][issue-330], [#401][issue-401], [#408][issue-408])

## catalog

출시된 상품의 정본이다. 외부에 노출하지 않는다. `gateway`에 라우팅이 없다. 출시는 Kafka로 받고, 상품 조회는 내부 API(`/internal/`)로 답한다. 고객용 조회는 store 단계에서 `store`가 맡는다.

| 요청 | 호출자 | 성공 | 실패 |
|---|---|---|---|
| `GET /internal/products?after=&size=20` 상품 목록. 상품 코드 순이고 `after`(앞 응답의 `next`) 뒤의 상품부터 싣는다. 스냅샷은 싣지 않는다([#476][issue-476]) | 키가 등록된 서비스 | `200`과 `items`, `size`, `next`. 더 읽을 것이 없으면 `next`는 `null`이다 | `size`가 1~100을 벗어나거나 `after`가 50자를 넘으면 `400` |
| `GET /internal/products/{productCode}` 상품 하나. 지금 출시된 스냅샷을 포함한다 | 키가 등록된 서비스 | `200`과 상품 | 없는 상품 코드면 `404` |

- 테이블은 둘이다. `product`는 상품 코드마다 한 행이고, `product_release`는 출시 요청마다 한 행인 이력이다(`release`는 MySQL의 예약어라 쓰지 않는다).
- 출시는 Kafka로 받는다([#450][issue-450]). topic `studio.release-requested`를 group `catalog`로 읽어(`ReleaseRequestConsumer`) `ReceiveRelease`에 넘긴다. 본문은 `releaseRequestId`(`rel_`)와 `snapshot`(승인된 심사 요청의 스냅샷)이다. `POST /internal/releases`는 없어졌다.
- 결과는 이벤트로 알린다. 상품, 출시 이력과 같은 transaction에 table `outbox`의 한 행을 넣고, 커밋한 직후 한 번 발행한다. 실패하면 relay가 `CATALOG_OUTBOX_INTERVAL`(기본 1초)마다 다시 발행한다. key는 출시 요청 id다.
  - 반영했으면 topic `catalog.release-completed`에 `releaseRequestId`, `releasedAt`을 발행한다. `releasedAt`은 출시 이력을 저장한 시각이다.
  - 받을 수 없으면 topic `catalog.release-rejected`에 `releaseRequestId`, `rejectedAt`, `reason`을 발행한다. `reason`은 `INVALID_RELEASE`(값이 빠졌거나 틀림) 또는 `PRODUCT_CODE_TAKEN`(다른 프로젝트가 출시한 상품 코드)이다. 이때 상품과 출시 이력은 남지 않는다. `PRODUCT_CODE_TAKEN`은 출시 이력을 먼저 넣어 그 id를 차지한 뒤에 알게 되므로, 같은 트랜잭션에서 방금 넣은 그 이력 행을 지우고 거절한다(`ReleaseRejector.rejectProductCodeTaken`). 커밋된 행을 지우는 것이 아니고, 이 저장소에서 `delete` 문은 이것 하나다([#497][issue-497]). HTTP일 때 `400`(`CATALOG-003`), `409`(`CATALOG-004`)로 답하던 경우이고 그 코드는 쓰지 않는다.
  - 출시 요청 id를 읽을 수 없으면 알릴 대상이 없어 error 로그만 남긴다. JSON이 아니거나 출시 요청 id의 type이 틀린 메시지는 넘긴다(dead letter topic). `snapshot` 안의 type이 틀린 요청은 넘기지 않고 `INVALID_RELEASE`로 거절한다([#466][issue-466]).
- 멱등 키는 출시 요청 id다. 이미 출시 이력이 있는 id를 다시 받으면 상품을 건드리지 않고 결과도 다시 발행하지 않는다.
- 상품은 upsert 한 문장으로 반영한다. 상품 코드가 없으면 만들고, 같은 프로젝트의 더 높은 `contentVersion`이면 내용을 교체한다. 같거나 낮은 버전이면 이력만 남기고 상품은 그대로 둔다(완료는 발행한다). `first_released_at`은 처음 값을 유지한다.
- 스냅샷은 받은 그대로 JSON으로 저장한다. 내용의 규칙은 `studio`가 검증한 것을 믿고, 키로 쓰는 값의 모양만 본다.
- 상품 조회는 `INTERNAL_TOKEN_KEYS`에 키가 등록된 서비스면 된다([#356][issue-356]). `store`의 키는 `store:`로 등록한다([#367][issue-367]). 목록은 projection으로 스냅샷 컬럼을 읽지 않는다.
- 내부 API의 호출자는 서비스뿐이다. 내부 토큰의 principal은 `ServiceCaller` 하나이고, 경로 규칙은 `api/SecurityConfiguration.kt`에 있다.
- 오류 코드의 목록은 `catalog`의 `api/ErrorCode.kt`에 있다.

(근거: [#352][issue-352], [#355][issue-355])

## store

출시된 상품의 조회를 맡는다. `catalog` 상품의 조회용 사본(`product`)을 자기 DB에 둔다. 정본은 `catalog`다. 조회 API는 인증 없이 응답한다([#368][issue-368]). `gateway`가 세 경로를 로그인 없이 `store`로 라우팅한다([#369][issue-369]).

| 요청 | 성공 | 실패 |
|---|---|---|
| `GET /products?page=&size=&q=&genres=&sort=` 상품 목록·검색 | `200`과 `items`, `page`, `size`, `total`. 항목은 `productCode`, `title`, `shortDescription`, `thumbnailUrl`, `price`, `currency`, `genres`, `firstReleasedAt` | `page`(0~10000), `size`(1~100)가 범위 밖이면 `400`(`STORE-002`). `q`, `genres`, `sort`가 틀리면 `400`(`STORE-003`) |
| `GET /products/{productCode}` 상품 상세 | `200`과 목록의 값에 `videoUrl`, `content`, `buildVersion`, `releasedAt`을 더한 것 | 없는 상품 코드면 `404`(`STORE-001`) |
| `GET /genres` 장르 목록 | `200`과 `items`(장르 코드 10개) | |

- `q`: 제목의 부분 일치다. 대소문자를 구분하지 않고 앞뒤 공백을 지운다. 100자 이하. LIKE 특수 문자(`%`, `_`, `!`)는 이스케이프해 문자 그대로 찾는다.
- `genres`: 고른 장르를 모두 가진 상품만 답한다(AND). `genres=RPG,ACTION`과 `genres=RPG&genres=ACTION` 둘 다 받는다. 모르는 코드나 중복은 `400`이다. 장르 코드는 `studio`와 같은 10개를 `store`의 `domain/Genre.kt`에 둔다.
- `sort`: `NEWEST`(기본, 최초 출시 시각 내림차순), `PRICE_ASC`, `PRICE_DESC`. 마지막 정렬 키는 상품 코드다. 재출시는 최초 출시 시각을 바꾸지 않아 `NEWEST` 순서가 바뀌지 않는다.
- 값이 빈 파라미터(`q=`, `genres=`, `sort=`)는 없는 것으로 본다.
- 목록은 본문(`content`)을 select하지 않는다. 검색 SQL은 조건에 따라 where 절을 조립하고(`storage/ProductSearchRepository.kt`), 입력값은 모두 바인딩 파라미터다.
- 응답에 소유자, 프로젝트 id, 빌드 파일 정보는 없다. 사본에 옮기지 않는 값이다.
- inbound 인증이 없어 Spring Security를 넣지 않았다. 컨트롤러에 있는 경로만 응답하고 나머지는 `404`다.
- 오류 코드의 목록은 `store`의 `api/ErrorCode.kt`에 있다.

- 동기화는 polling이다([#367][issue-367]). 기동 직후 한 번, 그 뒤로 회차가 끝나고 `STORE_SYNC_INTERVAL`(기본 10초)마다 돈다. 스케줄러 스레드가 하나라 회차가 겹치지 않는다.
- 한 회차는 `catalog`의 `GET /internal/products`를 처음부터 `next`가 `null`일 때까지(100개씩) 읽는다. page 번호가 아니라 앞 페이지의 마지막 상품 코드 뒤를 읽으므로(keyset) 페이지 수의 상한이 없다([#476][issue-476]). 전에는 page가 10000을 넘는 상품을 읽지 못했다. 사본이 없거나 목록의 `contentVersion`이 사본보다 높은 상품만 `GET /internal/products/{productCode}`로 받아 반영한다. 바뀐 상품이 없으면 목록 호출만 한다.
- 반영은 upsert 한 문장이고 조건은 "사본이 없거나 버전이 더 높다"이다. 같거나 낮은 버전으로는 바뀌지 않는다. 신구 판정은 `contentVersion`만 쓴다.
- `catalog` 호출 동안 DB 트랜잭션을 열지 않는다. 호출이 실패하면(연결 실패, 타임아웃 1초/5초, `4xx`, `5xx`, 읽지 못한 응답) 그 회차를 중단하고 다음 회차에 처음부터 다시 읽는다. 그때까지 반영한 사본은 남는다.
- 사본에는 공개 값만 옮긴다: 상품 코드, 버전, 제목, 짧은 소개, 썸네일, 영상, 본문, 가격, 통화, 장르, 빌드 버전, 최초 출시 시각, 출시 시각. 소유자, 프로젝트 id, 빌드 파일 정보는 옮기지 않는다.
- 출시부터 사본 반영까지 최대 한 주기만큼 지연된다. `catalog`에서 상품이 삭제되는 경우는 아직 없어 사본 삭제도 없다.
- 준비 상태(`NOT_READY`)는 없다. 첫 회차 전에는 사본이 비어 있을 뿐이다.
- 회차마다 전체를 읽는 polling은 이벤트가 생기는 10단계에서 복구 경로로 남기고, 정상 경로는 이벤트 수신으로 바꾼다.

(근거: [#364][issue-364], [#367][issue-367], [#368][issue-368])

## order

구매자의 주문을 맡는다. 상품의 값(`title`, `price`, `currency`, `contentVersion`)은 주문할 때 정본인 `catalog`에서 읽어 주문에 저장한다. 이후 상품이 바뀌어도 주문은 그대로다. `gateway`가 세 경로를 로그인 필요 경로로 `order`에 라우팅한다([#378][issue-378]).

| 요청 | 호출 가능 | 성공 | 실패 |
|---|---|---|---|
| `POST /orders` 주문을 만든다. `requestId`(UUID), `productCode`, `contentVersion`, `amount`를 받는다 | 구매자(`MEMBER`) | 새 주문이면 `201`, 같은 `requestId`의 주문이 있으면 `200`. 본문은 `id`, `requestId`, `productCode`, `title`, `contentVersion`, `amount`, `currency`, `status`, `createdAt`, `expiresAt` | 입력이 규칙에 맞지 않으면 `400`, 없는 상품이면 `404`, 버전이나 가격이 다르면 `409`, 가격이 0이면 `409`, 같은 `requestId`로 다른 내용이면 `409`, `catalog`에서 읽지 못하면 `502` |
| `GET /orders?page=&size=` 내 주문의 목록. 최근 순이다 | 구매자(`MEMBER`) | `200`. `items`(주문 생성의 응답과 같은 필드), `page`, `size`, `total`. 기본값은 `page` 0, `size` 20 | `page`가 0~10000, `size`가 1~100 밖이면 `400` |
| `GET /orders/{orderId}` 내 주문 하나 | 구매자(`MEMBER`) | `200`. 주문 생성의 응답과 같은 본문 | 없는 주문, 남의 주문, 형식이 틀린 id는 `404` |

- 요청의 `contentVersion`과 `amount`는 구매자가 본 값이다. `catalog`의 지금 값과 다르면 `409`(`ORDER-005`)로 답한다. 주문에는 요청 값이 아니라 `catalog`에서 읽은 값을 저장한다.
- 멱등 키는 본문의 `requestId`다. unique는 (구매자, `requestId`)다. 같은 키의 재요청은 `catalog`를 호출하지 않고 저장된 주문을 답한다. 그 사이 상품이 바뀌었어도 같다. 대소문자만 다른 UUID는 같은 키다.
- 같은 키의 요청이 동시에 오면 유일 제약이 하나만 통과시키고, 나머지는 저장된 주문을 `200`으로 답한다.
- `catalog` 호출 동안 DB 트랜잭션을 열지 않는다. DB 쓰기는 주문 저장 하나다. 호출이 실패하면(연결 실패, 타임아웃 1초/5초, `404` 밖의 `4xx`, `5xx`, 읽지 못한 응답) 주문은 저장되지 않고, 같은 키로 다시 요청하면 된다.
- 상태는 `PENDING`, `PAYMENT_PROCESSING`, `PAID`, `FAILED`, `EXPIRED`다. 주문은 `PENDING`으로 생긴다. `expiresAt`은 생성 30분 뒤이고, 이 시각까지 결제를 시작할 수 있다.
- 만료 처리는 scheduler다([#391][issue-391]). 기동 직후 한 번, 그 뒤로 회차가 끝나고 `ORDER_EXPIRY_INTERVAL`(기본 1분)마다 `expiresAt`이 지난 `PENDING` 주문을 `EXPIRED`로 바꾼다. `PAYMENT_PROCESSING`은 건드리지 않는다. 여러 행을 한 문장으로 바꾸는 조건부 update라 인스턴스가 여럿이어도 같은 주문은 한 번만 바뀐다. admission이 잠근 주문은 그 transaction이 끝난 뒤의 상태로 다시 보므로 둘 중 하나만 통과한다. 만료 시각부터 `EXPIRED`가 되기까지 최대 한 주기가 걸리지만, 그 사이에도 admission은 만료 시각으로 거절한다.
- 같은 상품의 주문이 여러 개 생기는 것은 막지 않는다. 이미 보유한 상품인지는 license 단계에서 확인한다.
- 조회는 자기 주문만 본다. 남의 주문은 없는 주문과 같은 `404`(`ORDER-010`)다. 목록의 정렬은 `createdAt` 역순이고, 같으면 id 역순이다. 조회는 `catalog`를 호출하지 않는다.
- 결제 전의 상태 전환(admission)은 `payment`가 내부 API로 요청한다([#390][issue-390]). `payment`가 서명한 서비스 토큰만 받는다.

  | 요청 | 성공 | 실패 |
  |---|---|---|
  | `POST /internal/orders/{orderId}/payment-admission` 결제 전. `paymentId`, `buyerId`를 받는다. `replaces`(이 결제가 대신하는 취소된 앞 결제 id의 배열)는 없거나 비어도 된다 | `200`. `PENDING → PAYMENT_PROCESSING`. `orderId`, `paymentId`, `amount`, `currency`, `expiresAt` | 없는 주문, 남의 주문은 `404`. 만료됐으면 `409`(`ORDER-011`). 끝난 주문이거나 다른 결제가 진행 중이면 `409`(`ORDER-012`) |

  - 주문이 `replaces`에 든 결제 가운데 하나로 `PAYMENT_PROCESSING`이고 만료 전이면 상태는 그대로 두고 결제 id만 새 결제로 바꾼다([#493][issue-493], [#517][issue-517]). 취소된 앞 결제의 `CANCELED`는 Kafka로 와서 늦을 수 있다. 그 반영을 기다리지 않고 다시 결제할 수 있게 한다. `payment`는 앞 결제가 취소된 뒤에만 새 결제를 만들므로, `order`는 `replaces`의 결제가 모두 취소됐다는 `payment`의 말을 믿는다.
  - 지금 주문을 잡은 결제가 `replaces`에 없으면 바꾸지 않는다. 늦게 닿은 옛 admission이 새 결제를 밀어내지 못한다. 바꾼 뒤에 도착한 앞 결제의 `CANCELED`는 그 결제가 잡고 있지 않은 주문의 것이라 그대로 둔다.
  - 만료 시각이 지났으면 바꾸지 않고 `409`(`ORDER-011`)다. 주문은 앞 결제의 `CANCELED`가 오면 `PENDING`을 거쳐 만료된다.

- 결제 결과는 Kafka로 받는다([#447][issue-447]). topic `payment.payment-result`를 group `order`로 읽어(`PaymentResultConsumer`, consume = 받아서 처리하다) 주문에 적용한다. `PAID`, `FAILED`는 주문을 끝내고 `CANCELED`는 `PENDING`으로 되돌린다. `POST /internal/orders/{orderId}/payment-result`는 없어졌다.
  - 본문은 `orderId`, `paymentId`, `outcome`이다. 같은 주문의 결과는 key(주문 id)가 같아 발행된 순서대로 온다.
  - 받아들일 수 없는 결과(읽을 수 없는 본문, 규칙에 맞지 않는 입력, 없는 주문, 그 결제로 진행 중이 아닌 주문)는 error 로그를 남기고 `payment.payment-result.dlt`에 보관한 뒤 넘긴다([#464][issue-464]). `payment`에 되돌려 보내지 않는다.
  - `CANCELED`는 다르다. 그 결제가 잡고 있지 않은 주문이면 되돌릴 것이 없으므로 그대로 둔다([#463][issue-463]). 없는 주문의 `CANCELED`도 같아서 dead letter topic에 남기지 않는다([#471][issue-471]). `payment`는 admission을 받기 전에 끊긴 결제도 취소하고 알리기 때문이다. 그 결제로 이미 끝난 주문(`PAID`, `FAILED`)의 `CANCELED`만 넘긴다.
  - 그 밖의 예외(DB에 닿지 못함 등)는 같은 메시지를 다시 읽는다. 간격은 1초에서 시작해 두 배씩 늘고 30초를 넘지 않는다. 횟수 제한은 없다. 그동안 그 partition의 뒤 메시지는 기다린다(`api/ConsumerConfiguration`).
- 주문이 `PAID`가 되면 그 사실을 Kafka에 발행한다([#527][issue-527]). topic은 `order.order-paid`, key는 주문 id다. "누가 무엇을 샀는지"를 읽는 쪽이 `order`를 다시 조회하지 않게 한다. `license`가 읽는다([#526][issue-526], [#529][issue-529]).
  - 본문은 `orderId`, `buyerId`, `productCode`, `title`, `contentVersion`, `paidAt`이다. `title`과 `contentVersion`은 주문에 저장된 구매 시점의 값이다. `paidAt`은 `order`가 결제 결과를 적용한 시각이고 `orders.paid_at`에 저장한다.
  - 주문을 `PAID`로 바꾸는 transaction에서 table `outbox`에 한 행을 넣는다(`ApplyPaymentResult`). 커밋한 직후 한 번 발행하고, 실패하면 relay가 `ORDER_OUTBOX_INTERVAL`(기본 1초)마다 다시 발행한다. `payment`의 `PAID`가 아니라 `order`가 받아들인 `PAID`만 발행된다. 넘긴 결과는 발행하지 않는다.
  - 주문 하나에 한 행만 넣는다. 같은 `PAID` 결과를 다시 받으면 주문이 이미 `PAID`라 넣지 않는다. 발행은 at-least-once라 같은 메시지가 topic에 두 번 들어갈 수 있다. 읽는 쪽이 `orderId`에 멱등해야 한다.
- admission과 결제 결과는 둘 다 `paymentId`에 멱등하다. 같은 것을 다시 받으면 그대로다. 전환은 주문 행을 잠그고 읽은 뒤(`select ... for update`) 코드에서 판단하고 바꾼다([#522][issue-522]). 같은 주문에 동시에 온 것은 하나씩 순서대로 처리된다. 규칙은 `Order`의 메서드에 있다.
- 응답에 구매자 id는 없다. table 이름은 `orders`다(`order`가 SQL 예약어다).
- 오류 코드의 목록은 `order`의 `api/ErrorCode.kt`에 있다.

(근거: [#374][issue-374], [#376][issue-376], [#377][issue-377], [#385][issue-385], [#390][issue-390], [#391][issue-391])

### 내부 토큰

게이트웨이는 액세스 토큰을 검사한 뒤, 누구의 요청인지를 서명한 내부 토큰에 담아 뒤 서비스로 넘긴다. 뒤 서비스는 서명을 확인한 뒤에만 그 계정 id와 계정 타입을 쓴다.

| 항목 | 값 |
|---|---|
| 헤더 | `X-Internal-Token` |
| 형식과 서명 | JWT, HS256. 키는 뒤 서비스마다 다르다 |
| `kid` | 서명한 키의 식별자. 확인하는 쪽은 키 둘을 함께 둘 수 있다 |
| `iss` | `gateway`. 서비스가 서비스를 부를 때는 아래 절을 따른다 |
| `aud` | 받는 서비스의 이름(예: `auth`). 다른 서비스에게 간 토큰은 받지 않는다 |
| `sub` | 계정 id |
| `account_type` | 계정 타입(`MEMBER`, `CREATOR`, `REVIEWER`). 가입 뒤에 바뀌지 않는 값이라 토큰에 실어도 낡지 않는다 |
| `exp` | 발급 뒤 60초 |

- 확인하는 코드는 서비스마다 다시 쓴다. 공유하는 것은 위의 약속이다.
- 키를 바꾸는 순서: 뒤 서비스에 새 키를 더한다 → 게이트웨이가 새 키로 서명한다 → 뒤 서비스에서 옛 키를 뺀다.
- 내부 토큰이 확인해 주는 것은 "누구이고 어떤 타입의 계정인가"까지다. 그 계정이 무엇을 할 수 있는지는 자원을 가진 서비스가 확인한다. 창작자만 쓰는 API라면 그 서비스가 `account_type`을 본다.
- `auth`는 자기 DB에 타입이 있어서 `account_type`을 읽지 않는다. `studio`는 이 값으로 창작자인지 확인한다.
- 서명은 위조를 막는다. 내부 통신을 엿본 사람이 60초 안에 그대로 다시 보내는 것은 막지 못한다.
- 뒤 서비스의 포트는 밖에 열지 않는다. 가입, 로그인, 토큰 검사처럼 내부 토큰 없이 부르는 API는 포트에 직접 닿으면 부를 수 있다.

(근거: [#9][issue-9])

### 서비스가 서비스를 부를 때

게이트웨이를 거치지 않고 뒤 서비스가 다른 뒤 서비스를 부르는 호출이 있다(예: 심사를 요청할 때 `studio`가 `review`를 부른다). 사용자의 요청을 넘기는 것이 아니라 서비스 자신의 일이므로, 누구의 요청인지가 아니라 "어느 서비스가 부르는가"를 밝힌다. 위의 내부 토큰 약속을 그대로 쓰고, 아래만 다르다.

| 항목 | 게이트웨이가 넘길 때 | 서비스가 부를 때 |
|---|---|---|
| `iss` | `gateway` | 부르는 서비스의 이름(예: `studio`) |
| `aud` | 받는 서비스의 이름 | 같다 |
| `sub`, `account_type` | 계정 id와 계정 타입 | 싣지 않는다. 사용자가 아니라 서비스가 부르는 것이다 |
| 받는 경로 | 밖에 여는 경로 | `/internal/`로 시작하는 경로 |
| 헤더, 형식과 서명, `kid`, `exp` | 위 표와 같다 | 같다 |

- **키는 부르는 쪽과 받는 쪽의 짝마다 하나다.** `studio`가 `review`를 부를 때 쓰는 키와 `gateway`가 `review`에 넘길 때 쓰는 키는 다르다.
- **받는 쪽은 키마다 누구의 키인지를 묶어 둔다.** `INTERNAL_TOKEN_KEYS`의 항목을 `발급자:키 식별자:비밀 값`으로 적는다(예: `studio:k1:<base64>`). 발급자를 적지 않은 항목(`키 식별자:비밀 값`)은 `gateway`의 키다.
- **확인 순서**: `kid`로 키를 찾아 서명을 확인한다. 그 키의 주인과 `iss`가 같은지 본다. `aud`가 자기 이름인지 본다. 만료를 본다. 하나라도 어긋나면 `401`이고, 어느 것이 어긋났는지는 응답에 적지 않는다.
- 키의 주인과 `iss`를 맞춰 보는 이유: 맞춰 보지 않으면 `gateway`의 키를 가진 쪽이 `iss`에 `studio`라고 적어 `studio`인 척할 수 있다. 키 하나가 새도 그 키의 주인 행세만 할 수 있게 한다.
- **경로를 나눈다.** `/internal/` 경로는 `iss`가 서비스인 토큰만 받고, 나머지 경로는 `iss`가 `gateway`인 토큰만 받는다. 사용자의 토큰으로 `/internal/`을 부르거나 서비스의 토큰으로 사용자용 경로를 부를 수 없다.
- `gateway`는 `/internal/` 경로를 넘기지 않는다. 라우팅 목록에 적지 않는 것으로 지킨다.
- 부르는 쪽은 상대의 주소와 서명 키를 환경 변수로 받는다. 이름은 `gateway`의 것과 같은 모양이다(예: `store`의 `CATALOG_URL`, `CATALOG_INTERNAL_TOKEN_KID`, `CATALOG_INTERNAL_TOKEN_KEY`). `store`와 `order`가 `catalog`의 상품을 이 방식으로 조회한다. 알림(심사 요청, 판정 결과, 출시 요청, 결제 결과)은 Kafka로 옮겨서 이 방식을 쓰지 않는다.
- 서비스의 토큰이 밝히는 것은 "어느 서비스인가"까지다. 그 호출이 어느 사용자의 행동에서 나왔는지 받는 쪽이 알아야 하면 요청 본문에 값으로 싣는다. 받는 쪽은 그 값을 부른 서비스의 주장으로 다룬다.
- 이 약속을 처음 쓰는 곳은 `review`가 심사 요청을 받는 경로다([#330][issue-330]). 부르는 쪽은 심사를 요청받은 `studio`다([#331][issue-331]). 반대 방향으로는 `review`가 판정을 `studio`에 알린다([#334][issue-334]).

(근거: [#324][issue-324], [#329][issue-329])

## payment

구매자의 재화(캐시)를 맡는다. 1 캐시는 1원이다. 주문 결제는 재화 차감으로 한다([#385][issue-385]). 밖에서는 `gateway`를 거쳐 호출한다([#394][issue-394]).

| 요청 | 호출 가능 | 성공 | 실패 |
|---|---|---|---|
| `GET /wallet` 내 잔액 | 구매자(`MEMBER`) | `200`. `balance`. 한 번도 충전하지 않았으면 0 | |
| `POST /wallet/charges` 충전. `requestId`(UUID), `amount`를 받는다 | 구매자(`MEMBER`) | 새 충전이면 `201`, 같은 `requestId`의 충전이 있으면 `200`. 본문은 `id`, `requestId`, `amount`, `balanceAfter`, `createdAt` | 입력이 규칙에 맞지 않으면 `400`, 같은 `requestId`로 다른 금액이면 `409`, 잔액 상한을 넘으면 `409` |
| `POST /payments` 주문을 재화로 결제. `orderId`를 받는다 | 구매자(`MEMBER`) | 새로 결제했으면 `201`, 이미 결제한 주문이면 `200`. 본문은 `id`, `orderId`, `method`, `amount`, `currency`, `status`, `createdAt`, `paidAt` | `orderId`가 주문 id가 아니면 `400`. 없는 주문, 남의 주문은 `404`. 만료된 주문은 `409`(`PAYMENT-008`), 끝난 주문은 `409`(`PAYMENT-009`), 잔액 부족은 `409`(`PAYMENT-010`). `order`를 호출하지 못하면 `502` |
| `GET /payments/{paymentId}` 내 결제 하나 | 구매자(`MEMBER`) | `200`. 본문은 `POST /payments`와 같다 | 없는 결제, 남의 결제, 형식이 틀린 id는 `404` |

- PG가 없다([#387][issue-387]). 충전은 요청한 금액을 그대로 잔액에 더한다. PG가 붙으면 충전 앞에 승인이 들어간다.
- 한 번의 충전은 1,000 이상 1,000,000 이하이고, 잔액의 상한은 10,000,000이다.
- table은 `wallet`(계정당 잔액 한 행)과 `wallet_entry`(원장)다. 잔액이 바뀔 때마다 원장에 한 줄을 넣고, 원장은 고치거나 지우지 않는다. 원장의 한 줄에는 그때의 잔액(`balance_after`)이 남는다.
- 충전은 먼저 잔액 행이 없으면 잔액 0으로 만들어 따로 commit한다(`WalletOpener`, [#523][issue-523]). 같은 계정의 첫 충전이 겹치면 늦은 쪽은 유일 제약 위반을 받고 넘어간다.
- 결제는 잔액 행을 만들지 않는다. 잔액 행이 없는 계정(충전한 적이 없다)의 결제는 잔액 부족(`PAYMENT-010`)이다. 없는 행은 잠그지 않고 조회로 먼저 본다. 없는 행을 `select ... for update`로 잠그면 gap lock이 다른 계정의 첫 충전까지 기다리게 한다.
- 충전의 나머지는 transaction 하나다. 잔액 행을 잠그고(`select ... for update`), 멱등 키를 확인하고, 잔액을 바꾸고, 원장에 기록한다. 잠금을 먼저 잡아서 같은 계정의 요청은 하나씩 순서대로 처리된다.
- 멱등 키는 본문의 `requestId`다. unique는 (계정, `requestId`)다. 같은 키의 재요청은 잔액을 바꾸지 않고 저장된 충전을 응답한다. `balanceAfter`도 그때의 값이다. 대소문자만 다른 UUID는 같은 키다.
- 응답에 계정 id는 없다. 누구의 잔액인지는 내부 토큰의 계정으로 정한다.
- 결제는 세 단계다([#393][issue-393], [#493][issue-493]). 단계마다 따로 커밋해서, 어디서 끊겨도 같은 요청을 다시 보내면 이어서 처리하고 두 번 차감하지 않는다.
  1. 결제 행(`payment`, `PROCESSING`)을 만든다. 이미 있으면 그것을 쓴다.
  2. 결제 행을 잠그고 `order`에 admission을 요청해 금액을 받은 뒤, 잔액 행을 잠그고 차감하고 원장에 `PAYMENT` 한 줄을 넣는다. 결과(`PAID`, `CANCELED`)는 같은 transaction에 outbox로 넣는다.
  3. 2번이 커밋되면 outbox library가 그 결과를 바로 한 번 전달해 본다([공유 library](#공유-library)). 실패해도 응답은 바뀌지 않는다. 남은 것은 relay가 전달한다.
- 다시 결제할 때 앞 결제의 `CANCELED`가 `order`에 반영되기를 기다리지 않는다([#493][issue-493]). admission을 요청할 때 그 계정이 그 주문에 만든 취소된 결제의 id를 모두 `replaces`로 함께 보낸다(`OrderAdmissionRequester`). 주문이 아직 그 가운데 하나의 몫으로 잡혀 있으면 `order`가 새 결제로 바꿔 잡는다. 가장 최근 것 하나만 보내면 주문을 잡은 결제와 엇갈릴 수 있다([#517][issue-517]). 취소된 결제가 주문을 잡은 채 그 `CANCELED`가 늦고, 다음 결제가 `order`에 닿기 전에 자동 취소된 경우다.
  - 전에는 결제를 시작하기 전에 그 주문의 outbox에 남은 결과를 먼저 발행했다([#418][issue-418]). 주문이 `PENDING`으로 돌아와야 새 결제의 admission이 통과했기 때문이다. 그 순서가 필요 없어져 `PayOrder`의 첫 단계와 "남은 결과가 있으면 `502`"를 없앴다.
  - 이미 결제한 주문을 다시 요청해도 그 요청은 결과를 다시 발행하지 않는다. 발행하지 못한 `PAID`는 relay가 발행한다.
- 결제의 상태는 `PROCESSING`, `PAID`, `CANCELED`다. 멱등 키는 계정과 `orderId`다. 한 계정이 한 주문에 만든 취소되지 않은 결제는 하나다(generated column `active`를 넣은 유일 제약, [#463][issue-463]). 결제 수단(`method`)은 `WALLET`뿐이다.
  - 결제 행은 구매자를 확인하기(admission) 전에 만들어진다. 그래서 unique를 주문이 아니라 주문과 계정에 건다. 다른 계정이 남의 주문 id로 만든 결제는 admission에서 `404`로 거절돼 취소되고, 처리 중에 끊겨 남더라도 실제 구매자의 결제를 막지 않는다. 주문이 두 번 결제되지는 않는다. `order`가 주문 하나에 결제 id 하나만 받아들인다.
- 처리하다 끊겨 `PROCESSING`으로 남은 결제는 scheduler가 취소한다([#463][issue-463]). `StalePaymentScheduler`(`api`, stale = 오래 방치된)가 `PAYMENT_STALE_INTERVAL`(기본 1분)마다 `CancelStalePayments`(`application`)를 호출하고, `StalePaymentCanceler`(`domain`, cancel = 취소하다)가 만든 지 `PAYMENT_STALE_AFTER`(기본 5분)가 지난 결제를 한 건씩 취소한다. 한 회차의 반복과 상한(100건)은 `StalePaymentSweeper`(`domain`, sweep = 남은 것을 차례로 치우다)가 맡는다([#497][issue-497]).
  - 한 건이 transaction 하나다. 후보의 id를 잠금 없이 읽고 그 가운데 하나를 primary key로 `for update skip locked` 잠근 뒤(아직 `PROCESSING`인지 이때 다시 본다) `CANCELED`로 바꾸고 결과를 outbox에 넣는다. 지금 처리 중인 결제는 2단계가 행을 잠그고 있어 잡히지 않는다.
  - 차감과 `PAID`는 한 transaction이라 잠근 뒤에도 `PROCESSING`인 결제는 차감되지 않은 결제다. 돌려줄 돈이 없다.
  - admission을 받은 뒤에 끊긴 결제면 주문이 `PAYMENT_PROCESSING`으로 묶여 있다. `CANCELED`를 받은 `order`가 `PENDING`으로 되돌린다. admission 전에 끊긴 결제와는 `payment`의 DB로 가를 수 없어서 기준 시간은 하나고 결과는 항상 알린다.
  - PG가 붙으면 이 규칙은 `WALLET` 결제에만 쓴다. 외부 결제는 결과를 조회한 뒤에 확정해야 한다([#387][issue-387]). 상태를 나누는 안은 [#461][issue-461]에 있다.
- 잔액이 부족하면 차감하지 않고 결제를 `CANCELED`로 끝낸 뒤 `order`에 `CANCELED`를 전달한다. 주문은 `PENDING`으로 돌아가고, 충전한 뒤 다시 결제하면 새 결제(새 id)가 생긴다. 주문이 돌아오기 전에 다시 결제해도 된다. 새 결제가 앞 결제를 대신한다. `order`가 admission을 거절한 결제(없는 주문, 만료, 끝난 주문)도 `CANCELED`로 끝낸다.
- 결과 전달은 outbox와 Kafka다([#407][issue-407], [#447][issue-447]). table `outbox`에 결제의 확정과 함께 한 행을 넣고, relay(scheduler)가 `PAYMENT_OUTBOX_INTERVAL`(기본 1초)마다 topic `payment.payment-result`에 발행한다. `order`가 그 topic을 읽는다. 그래서 발행이 실패해도 응답은 `201`이고, 구매자가 다시 요청하지 않아도 주문이 `PAID`가 된다.
  - relay는 전달할 행의 후보를 잠금 없이 읽고, 그 가운데 하나를 primary key로 `for update skip locked` 잠근 뒤, 보내고, 결과를 적는다. 한 건에 transaction 하나다. 인스턴스가 여럿이어도 된다. 발행하는 동안(broker의 답을 5초까지 기다린다) 그 행의 잠금과 DB 연결을 쥔다.
  - 같은 key(주문 id)의 행은 넣은 순서대로 보낸다. 앞선 행이 끝나지 않으면 뒤의 행을 집지 않는다.
  - 전달은 at-least-once다. 같은 결과가 topic에 두 번 들어갈 수 있고, `order`는 `paymentId`에 멱등하게 처리한다. 본문은 `orderId`, `paymentId`, `outcome`이고 key는 주문 id다.
  - broker에 닿지 못하거나 답을 받지 못하면 간격을 두고 다시 발행한다. 간격은 1초에서 시작해 두 배씩 늘고 5분을 넘지 않는다. 횟수 제한은 없다.
  - Kafka에는 받는 쪽의 거절(`4xx`)이 없다. broker가 받으면 발행된 것이다. `order`가 받아들일 수 없는 결과는 `order`가 error 로그를 남기고 넘긴다.
  - 발행과 반영은 따로다. `CANCELED`가 발행되지 않았거나 `order`가 아직 읽지 않았으면 주문은 앞 결제의 몫으로 남아 있다. 그 틈에 다시 결제해도 된다. admission의 `replaces`로 `order`가 새 결제로 바꿔 잡는다([#493][issue-493]). 전에는 이 틈에 `502`나 `409`(`PAYMENT-009`)를 받았다.
  - outbox와 relay의 코드는 `libs/outbox`에 있다([공유 library](#공유-library)). `payment`에는 종류와 payload를 정하는 `OutboxAppender`(`domain`)와 topic을 골라 발행하는 `KafkaOutboxSender`(`storage`)만 있다. 전송은 library의 port `OutboxSender`를 구현한 것이라, HTTP에서 Kafka로 옮길 때 이 구현만 바꿨다([#401][issue-401]).
  - 발행된 행은 지우지 않는다. 정리는 아직 없다.
- 결제 응답이 보장하는 것과 클라이언트가 할 일([#472][issue-472]). 결제의 확정(`payment`), Kafka 발행, 주문 반영(`order`)은 서로 다른 시점에 끝난다. 응답은 `payment`가 확정한 것까지만 말한다.

  | 응답 | 보장하는 것 | 보장하지 않는 것 | 클라이언트 |
  |---|---|---|---|
  | `201`, `200`(`PAID`) | 결제가 `PAID`로 확정됐고 잔액이 한 번 차감됐다. 결과는 outbox에 저장돼 있다 | 주문이 이미 `PAID`라는 것. 주문은 `order`가 결과를 읽은 뒤에 바뀐다. 보통 1초 안이고, broker에 닿지 못하는 동안은 늦어진다 | 주문이 `PAID`가 될 때까지 `GET /orders/{orderId}`를 간격을 두고 다시 조회한다. 결제를 다시 요청할 필요는 없다. 다시 요청해도 `200`으로 같은 결제를 받고 차감은 늘지 않는다 |
  | `409`(`PAYMENT-010` 잔액 부족) | 차감하지 않았고 결제는 `CANCELED`다 | 주문이 이미 `PENDING`으로 돌아왔다는 것 | 충전한 뒤 다시 결제한다. 주문이 돌아오기를 기다릴 필요는 없다 |
  | `409`(`PAYMENT-008`, `PAYMENT-009`), `404` | 차감하지 않았다 | | 주문을 조회해 상태를 확인한다. 만료된 주문은 새로 주문한다 |
  | `502`(`PAYMENT-012`) | 이 요청으로는 차감하지 않았다. 차감과 `PAID`는 한 transaction이다 | 주문의 상태. `order`가 주문을 결제의 몫으로 잡은 뒤(`PAYMENT_PROCESSING`)에 끊겼을 수 있다 | 같은 요청을 다시 보낸다. 같은 결제로 이어서 처리한다. 다시 보내지 않으면 `PAYMENT_STALE_AFTER` 뒤에 결제가 취소되고 주문은 `PENDING`으로 돌아온다. 그때 결제 가능 시간이 지나 있으면 `EXPIRED`가 된다 |
  | 응답을 받지 못했다(타임아웃) | 없다. 결제가 끝났을 수도 있다 | | 같은 `orderId`로 다시 요청한다. 끝난 결제면 `200`으로 그 결제를 받는다 |

  - 재요청은 언제나 같은 `orderId`로 한다. 멱등 키가 계정과 `orderId`라서 몇 번을 보내도 차감은 한 번이다.
  - 주문 조회를 반복할 때는 간격을 두고(예: 1초) 상한을 둔다(예: 30초). 상한을 넘으면 "결제는 끝났고 주문 반영이 늦어지고 있다"로 안내한다. 결과는 outbox에 남아 있어 broker가 돌아오면 발행된다.
  - 이 표의 동작은 두 서비스를 실제로 띄운 테스트가 확인한다([서비스를 함께 띄우는 테스트](#서비스를-함께-띄우는-테스트)).
- `PayOrder`(`application`)에는 단계의 순서만 있다([#415][issue-415]). 단계마다 따로 커밋해야 해서 `execute`에 `@Transactional`을 붙이지 않고, transaction은 단계를 맡은 Implement가 연다([코드 규칙](#코드-규칙)). 1단계는 `PaymentStarter.startIfAbsent`, 2단계는 `PaymentProcessor.process`(`domain`, process = 처리하다)다. `process`는 잠금, admission, 차감, 상태 변경과 outbox 추가(`OutboxAppender`)를 한 transaction으로 한다. 입력 검사는 `PaymentRequestValidator`다. 처리하는 사이 결제가 취소됐을 때 새 결제로 다시 하는 횟수(세 번)와 끝내 안 됐을 때의 `502`는 `PaymentRetrier`(`domain`, retry = 다시 시도하다)가 정한다([#495][issue-495]).
- 1단계의 결제 생성은 `insert` 하나뿐인 transaction이다(`PaymentAppender`). 취소되지 않은 결제가 이미 있으면 유일 제약 위반을 받고 있는 결제를 쓴다. `on duplicate key update`를 쓰지 않는 까닭은 [DB 규칙](#코드-규칙)에 있다. 앞 결제의 취소가 커밋되기를 함께 기다리던 생성 둘은 deadlock이 될 수 있다([#518][issue-518]). 되돌려진 쪽은 오류로 끝내지 않고 상대가 만든 결제를 읽는다(`ConcurrentPaymentStartException`). 아직 없으면 `PaymentRetrier`가 처음부터 다시 한다.
- 2단계는 `order`의 답을 기다리는 동안(타임아웃 1초/5초) 결제 행의 잠금과 DB 연결을 쥔다. 같은 주문의 요청이 엇갈려 취소된 결제로 주문을 다시 잡아 두는 일을 막기 위해서다. 잔액 행은 `order`의 답을 받은 뒤에 잠그므로 그동안 충전은 막히지 않는다.
- admission 호출은 port `OrderPaymentSender`(`domain`)와 구현 `HttpOrderPaymentSender`(`storage`)다. `KRW`가 아닌 금액을 받으면 차감하지 않고 `502`다.
- 오류 코드의 목록은 `payment`의 `api/ErrorCode.kt`에 있다.

(근거: [#385][issue-385], [#392][issue-392], [#393][issue-393], [#401][issue-401], [#407][issue-407])

## license

구매한 게임의 보관함과 보유권을 맡는다([#526][issue-526]). 결제된 주문 하나가 구매분 하나다. 구매분은 보관함에 들어가고(`STORED`), 구매자가 등록하면 보유권이 된다(`REGISTERED`). 보유한 게임의 조회는 아직 없다([#531][issue-531]).

- 결제 완료는 Kafka로 받는다([#529][issue-529]). topic `order.order-paid`를 group `license`로 읽어(`OrderPaidConsumer`) 구매분을 `STORED`로 저장한다(`StorePaidOrder`). 다른 서비스를 호출하지 않는다.
  - 구매분에는 본문의 `orderId`, `buyerId`, `productCode`, `title`, `contentVersion`을 저장한다. 구매 시점의 값이고 이후 상품이 바뀌어도 그대로다. `contentVersion`은 기록이다. 이후 버전도 같은 보유권으로 받는다. 본문의 `paidAt`은 읽지 않는다. 구매분의 시각(`acquired_at`)은 `license`가 저장한 시각이다.
  - 주문 하나에 구매분은 하나다(유일 제약 `order_id`). 같은 메시지를 다시 받으면 그대로 끝낸다. 같은 주문 id에 다른 내용이 와도 덮어쓰지 않는다.
  - 이미 가진 게임인지는 보지 않는다. 같은 구매자가 같은 게임을 다시 사면 구매분이 하나 더 보관함에 들어간다. `order`는 재구매를 막지 않는다.
  - 받을 수 없는 메시지(읽을 수 없는 본문, 빠진 필드, JSON type이 다른 값, 규칙에 맞지 않는 값)는 error 로그를 남기고 `order.order-paid.dlt`에 보관한 뒤 넘긴다. 그 밖의 예외(DB에 닿지 못함 등)는 같은 메시지를 다시 읽는다(`api/ConsumerConfiguration`. `order`의 것과 같은 규칙이다).
- 새 구매분은 `EntityManager.persist`로 넣는다(`LicenseRepository.append`). id를 앱이 정해서 `save`는 기존 행으로 보고 먼저 조회하기 때문이다. Entity에 `Persistable`을 두지 않는다. 다른 서비스는 [#535][issue-535]에서 바꾼다.
- 보관함은 구매자(`MEMBER`)만 쓴다([#530][issue-530]). 다른 계정 타입과 서비스는 403이다.
  - `GET /storage?page=&size=`는 내 `STORED` 구매분을 최근 순으로 답한다(`items`, `page`, `size`, `total`). 항목의 `registrable`은 지금 등록할 수 있는지다. 같은 게임을 이미 등록했으면 false다. 목록, 전체 수, `registrable`은 읽기 전용 transaction 하나에서 읽어 같은 시점의 값이다.
  - `POST /storage/{licenseId}/registration`은 구매분을 `REGISTERED`로 바꾸고 그 구매분을 답한다(200). 본문은 없다. 이미 등록한 구매분이면 그대로 답한다. 없는 구매분, 남의 구매분, 형식이 틀린 id는 모두 404(`LICENSE-004`)다.
  - 같은 게임을 이미 등록했으면 409(`LICENSE-005`)이고 구매분은 보관함에 남는다. 남는 구매분을 어떻게 쓸지(선물, 환불)는 아직 정하지 않았다.
  - 등록은 구매분의 행을 잠근 뒤 상태를 본다(`PurchaseRegistrar`). 가졌는지는 먼저 조회하지 않고 유일 제약에 맡긴다. 같은 게임의 구매분 둘을 동시에 등록해도 하나만 된다.
- table `license`. 구매자는 상품 하나에 등록된 구매분을 하나만 가진다(generated column `registered`를 넣은 유일 제약). 보관함의 구매분은 여럿일 수 있다. 환불에서 쓸 정지·회수 상태와 등록 이력은 환불 단계에서 정한다.
- 오류 코드의 목록은 `license`의 `api/ErrorCode.kt`에 있다.

## 코드 규칙

서비스의 코드는 기본으로 네 개의 개념 레이어로 나눈다. 이 구분이 맞지 않는 서비스는 다르게 가되, 그 이유를 이슈로 남긴다.

| 레이어 | 맡는 일 | 예 |
|---|---|---|
| Presentation | 외부 요청을 받고 응답을 만든다 | 컨트롤러, 요청·응답 타입 |
| Business | 업무의 흐름을 적는다. 상세 구현을 몰라도 흐름이 읽혀야 한다 | 서비스 |
| Implement | 업무를 이루는 상세 구현 로직을 가진 도구 클래스 | 조회, 저장, 검증을 맡는 클래스 |
| Data Access | DB나 다른 서비스 같은 자원에 접근한다 | 리포지토리, 다른 서비스 호출의 HTTP 구현 |

레이어 사이의 참조는 네 가지 규칙을 따른다.

1. 위에서 아래로만 참조한다.
2. 아래 레이어는 위 레이어를 참조하지 않는다.
3. 레이어를 건너뛰지 않는다. Business는 Data Access를 직접 참조하지 않고 Implement를 거친다.
4. 같은 레이어끼리는 참조하지 않는다. Implement만 예외로 서로 참조할 수 있다.

- 다른 서비스 호출은 port(interface)로 분리한다. port는 사용하는 쪽인 Implement(`domain`)에 두고, HTTP 구현(`Http...`)은 Data Access(`storage`)에 둔다. 호출, `domain` 값으로의 변환, 예외 변환은 구현이 맡는다. Business는 port만 주입받는다.
- 그래서 규칙 2에 예외가 하나 있다. Data Access는 port와 `domain`의 값, 예외를 참조할 수 있다. Presentation, Business, Implement class(`@Component`)는 참조하지 않는다.
- DB, 파일 저장소, 메일에는 인터페이스를 따로 만들지 않는다.
- DB 접근은 `storage`의 `<이름>Repository`가 맡는다([#419][issue-419]). Repository는 Spring Data JPA interface(`<이름>JpaRepository`)를 감싼 class고 `domain` 값을 받고 돌려준다. Entity와 `domain` 값의 변환, Spring Data type(`PageRequest`, `Sort`), DB 예외를 `domain` 예외로 바꾸는 일을 Repository가 한다. Implement는 Entity, `...JpaRepository`, Spring Data, JPA, Hibernate, DB 예외를 참조하지 않는다. Repository를 그대로 호출만 하는 Implement는 만들지 않는다. 다른 Implement가 Repository를 직접 쓴다. Business가 쓰는 Implement만 얇게 남는다(Business는 Repository를 직접 쓰지 못한다). 이 규칙은 `LayerRulesTest`가 검사한다(모든 서비스).
- 쿼리는 JPA로 쓴다(메서드 이름 쿼리, JPQL `@Query`, `@Lock`). native query는 JPA로 쓸 수 없을 때만 쓴다([#509][issue-509]). 지금 native인 것은 업무 변경과 함께 commit하는 "없으면 넣기" 둘(`review_receipt`, `product_release`), "버전이 높을 때만 덮어쓰기"(한 문장 upsert), 결제 생성의 `insert`뿐이다. `libs/outbox`의 `OutboxStore`와 `store`의 `ProductSearchRepository`는 JPA 대신 `JdbcClient`를 쓴다. library는 Entity에 기대지 않으려는 것이고, 검색은 조건에 따라 where 절이 달라져서다.

(근거: [#1][issue-1])

패키지는 넷으로 나눈다. 레이어 하나에 패키지 하나가 대응한다.

| 패키지 | 레이어 | 클래스 이름 |
|---|---|---|
| `api` | Presentation | `...Controller`, 요청·응답 타입 |
| `application` | Business | 기능 하나에 클래스 하나. 동사로 시작한다 (`RegisterAccount`, `Login`, `GetMyAccount`) |
| `domain` | Implement | 맡은 일을 이름 끝에 적는다 (`OrderPlacer`, `DuplicateAccountChecker`, `PasswordHasher`). 다른 서비스 호출의 port도 같다 (`CatalogProductReader`, `ReleaseSender`) |
| `storage` | Data Access | `...Entity`, `...Repository`(`domain` 값을 받고 돌려준다), `...JpaRepository`(Spring Data JPA interface). port의 구현은 `Http` + port 이름 (`HttpCatalogProductReader`, `HttpReleaseSender`) |

- Business 클래스는 `@Service`이고 공개 메서드는 `execute` 하나다. 그 기능의 흐름만 적는다. 조건 판단, 값 조립, 반복, 예외를 잡아 다시 처리하는 일은 Implement로 내린다.
  - 흐름으로 읽히는 한 줄 셋은 Business에 둔다([#457][issue-457]). 이미 처리한 요청이면 바로 끝낸다(`CreateOrder`의 `orderPlacer.findPlaced(...)?.let { return it }`). 결과가 있을 때만 다음 단계를 호출한다(`ApproveReview`의 `reviewDecider.approve(...)?.let { outboxAppender.appendReviewResult(it) }`). domain 값을 만든다(`RegisterAccount`의 `NewAccount(...)`).
  - 이 셋에서도 조건을 따지는 규칙(무엇이 중복인지, 언제 성립하는지)은 Implement에 있다. Business가 값을 비교하거나 조건을 조합해 예외를 던지면 Implement로 내린다.
- Implement의 이름은 table이 아니라 업무에서 하는 일로 짓는다(`OrderPlacer` = 주문을 넣는다, `OrderableProductFinder` = 주문할 수 있는 상품을 찾는다). `...Reader`, `...Appender`, `...Updater`는 조회나 저장만 할 때 쓴다. 판단이 들어가면 그 판단을 이름으로 가진 Implement를 따로 둔다([#415][issue-415], [#440][issue-440]).
  - 조회·저장으로 보는 것: 없으면 예외를 던진다, id와 시각을 채운다, 소유자 조건으로 조회한다(`OrderReader.get(buyerId, ...)`), 없을 때만 저장하고 결과만 돌려준다(`appendIfAbsent`), 행을 잠근다.
  - 판단: 업무 규칙 때문에 결과가 갈리는 것이다(거절, 무시, 멱등 처리, 충돌). 예: `OrderPaymentAdmitter`(결제해도 되는 주문인지 보고 받아들인다), `WalletBalanceChanger`(한도와 잔액 부족을 보고 잔액을 바꾼다), `CredentialVerifier`(아이디와 비밀번호가 한 계정의 것인지 확인한다), `ProjectChangeSaver`(바뀐 것이 있을 때만 저장한다), `ReviewRequestCloser`(심사 요청을 끝 상태로 바꾼다).
  - class는 한 이름으로 정확히 부를 수 없을 때 나눈다.
- 지금 시각은 `Clock` bean으로만 얻는다(`Instant.now(clock)`, [#440][issue-440]). bean은 서비스마다 `ClockConfiguration`에 있다. DB에 저장하는 서비스의 bean은 마이크로초 단위다(DB의 `datetime(6)`가 마이크로초까지 담는다). main 코드 어디서도 `Instant.now()`, `LocalDateTime.now()` 같은 인자 없는 `now()`와 `System.currentTimeMillis()`, `Clock.systemUTC()`를 직접 호출하지 않는다. `ClockConfiguration`만 예외다. `LayerRulesTest`(서비스)와 `ClockRulesTest`(`gateway`, `libs/outbox`)가 검사한다. 한 Implement만 쓰면 그 Implement가 얻고, 여러 단계가 같은 시각을 써야 하면 Business가 한 번 얻어 넘긴다(`catalog`의 `ReceiveRelease`). `libs/outbox`는 서비스의 `Clock` bean을 주입받는다.
- Implement 클래스는 `@Component`다. port는 interface이고 구현(`storage`)이 `@Component`다. `domain`의 나머지 타입(값, 예외)은 레이어 사이를 오가는 타입이다.
- 트랜잭션은 Business에서 연다(`execute`의 `@Transactional`). 여러 DB 작업을 하나로 묶어야 할 때만 연다.
  - 한 기능이 커밋을 여러 번 해야 하면 Business에는 열지 않고, 단계를 맡은 Implement의 메서드에 `@Transactional`을 둔다. Business에는 단계의 순서만 남는다. `TransactionTemplate`은 Business에 쓰지 않는다. 예: `payment`의 `PayOrder`는 `PaymentStarter.startIfAbsent`(안에서 `PaymentAppender.append`)와 `PaymentProcessor.process`가 각자 커밋한다.
  - 이런 Business에는 `@Transactional`을 붙이면 안 되는 이유를 주석으로 적는다. 붙이면 Implement의 트랜잭션이 거기에 합쳐져 커밋이 한 번이 된다.
  - Data Access에는 `@Transactional`을 두지 않는다. 예외는 하나다. 트랜잭션 밖에서 실행하는 SQL 한 문장(`@Modifying`)은 그 문장이 트랜잭션이어야 실행되므로 JPA repository의 그 메서드에 붙인다. `store`의 `ProductJpaRepository.upsertIfNewer`가 그렇다. 동기화는 `catalog` 호출 사이에 트랜잭션을 열지 않는다.
  - Business의 `TransactionTemplate`과 Data Access의 `@Transactional`은 `LayerRulesTest`가 검사한다([#497][issue-497]).
- 참조 규칙과 패키지 배치는 테스트(`LayerRulesTest`, ArchUnit)가 검사한다.

(근거: [#4][issue-4], [#306][issue-306])

### DB

DB는 MySQL 8.4(InnoDB)다([#492][issue-492]). DB를 쓰는 서비스는 모두 아래를 따른다.

- 문자열은 byte 그대로 비교한다. table마다 `default charset = utf8mb4 collate = utf8mb4_0900_bin`을 적는다. MySQL의 기본 collation은 대소문자를 구분하지 않아서, 적지 않으면 유일 제약과 조회의 뜻이 바뀐다.
- 시각은 `datetime(6)`에 UTC로 저장한다. driver의 `connectionTimeZone`과 Hibernate의 `hibernate.jdbc.time_zone`을 UTC로 둔다(`application.yml`).
- 격리 수준은 MySQL의 기본값인 REPEATABLE READ다. transaction은 첫 일반 조회(잠금 없는 `select`) 때의 snapshot을 끝까지 본다. 그래서 다른 transaction을 기다린 뒤에 읽는 값이 최신이어야 하면, 그 transaction에서 잠금(`select ... for update`)이나 쓰기를 일반 조회보다 먼저 한다. 순서가 바뀌면 기다리는 동안 상대가 commit한 행이 보이지 않는다.
- "없으면 넣기"는 같은 transaction에 다른 쓰기가 있는지로 가른다([#523][issue-523]).
  - 저장 하나뿐이면 JPA로 저장하고(`saveAndFlush`) 유일 제약 위반을 Repository가 받는다. 그 위반이 나면 받아도 그 transaction은 rollback으로 표시되므로, 저장만 하는 transaction이어야 한다. `auth`의 심사자 계정, `payment`의 잔액 행(`WalletOpener`)과 결제 생성(`PaymentAppender`)이 그렇다.
  - "이 id를 차지했다"와 그 뒤의 업무 변경이 함께 commit돼야 하면 native로 쓴다. 예외 없이 0을 돌려줘서 transaction이 살아 있다. `review`의 `review_receipt`, `catalog`의 `product_release`가 그렇다. 따로 commit하면 차지만 하고 끊겼을 때 다시 전달된 요청을 이미 받은 것으로 넘긴다.
- native "없으면 넣기"는 `insert ... on duplicate key update <pk> = <pk>`로 쓴다. 넣었으면 1, 이미 있으면 0을 돌려준다. "버전이 높을 때만 덮어쓰기"는 column마다 `if(new.content_version > content_version, new.<column>, <column>)`로 적고 비교에 쓰는 column을 맨 끝에 바꾼다(`store`의 `upsertIfNewer`). 넣었으면 1, 바꿨으면 2, 그대로면 0이다. 이 구분은 driver 설정 `useAffectedRows=true`가 있어야 된다(`application.yml`). `insert ignore`는 쓰지 않는다. 겹침 말고도 길이 초과, `not null` 위반까지 넘어가기 때문이다.
  - 예외: 겹치는 행을 다른 transaction이 오래 잠그고 그 유일 index의 값을 바꾸는 table에는 쓰지 않는다. `on duplicate key update`는 겹친 유일 index 항목을 잠근 채 그 행의 잠금을 기다려서, 행을 잠그고 index 값을 바꾸려는 쪽과 deadlock이 된다. 그냥 `insert`를 하고 유일 제약 위반을 받는다. `payment`의 결제 생성이 그렇다(`PaymentAppender`). 결제 행은 `order`의 답을 기다리는 동안 잠겨 있고, 취소되면 `active`가 바뀐다.
- 잠금 조회(`for update`)는 primary key로 한 행만 잡는다. REPEATABLE READ에서 잠금 조회는 조건에 맞는 행만이 아니라 찾느라 읽은 index 범위를 모두 잠근다(next-key lock). 조건으로 대상을 찾아야 하면 후보의 id를 잠금 없이 먼저 읽고, id마다 `where id = ? and <조건> for update`로 다시 확인하며 잠근다(`libs/outbox`의 `OutboxStore`). 이때 둘을 지킨다. 후보를 고른 조건 가운데 그 사이 바뀔 수 있는 것은 잠글 때 모두 다시 본다(상태, 다음 시도 시각). 읽은 후보를 하나도 잠그지 못했으면 그 뒤의 후보를 이어서 읽는다(keyset). 앞의 몇 건이 잠겼다고 "없다"고 답하지 않는다.
- 조건이 붙은 유일 제약(partial unique index)은 MySQL에 없다. 조건에 맞으면 1, 아니면 `null`인 generated column을 두고 그 column을 넣어 unique를 건다. `null`은 서로 겹치지 않는다.
- migration 파일 하나에는 DDL 한 문장만 둔다. MySQL은 DDL을 rollback하지 못해서, 여러 문장 가운데 하나가 실패하면 절반만 적용된 채 남는다. PostgreSQL 때의 migration은 옮기지 않고 table마다 `create table` 하나로 다시 썼다(배포한 적이 없어 옮길 데이터가 없다).
- 위 셋(문자열 비교, 시각, 격리 수준)은 서비스의 `DatabaseSettingsTest`가 실제 DB에서 확인한다.

### 공유 library

서비스들이 함께 쓰는 코드는 `libs/<이름>`에 독립 Gradle 빌드로 둔다. 지금은 `libs/outbox` 하나고 `payment`, `review`, `studio`, `catalog`가 쓴다.

- 참조는 composite build다. 서비스의 `settings.gradle.kts`에 `includeBuild("../libs/outbox")`를 적고, `build.gradle.kts`에 `implementation("esd:outbox")`를 적는다. 좌표는 library의 `group`(`esd`)과 `rootProject.name`이다. Gradle이 이 좌표를 저장소 안의 빌드로 바꿔 함께 컴파일한다. artifact 저장소에 올리지 않고 버전도 적지 않는다. 서비스의 독립 빌드는 그대로다.
- 공유하는 것은 업무를 모르는 기술 코드뿐이다. 오류 코드의 값, 이벤트와 API의 본문 타입, domain 모델은 서비스마다 둔다.
- library는 서비스의 package(`com.esd.<서비스>`)를 참조하지 않는다. 서비스마다 다른 것(받는 서비스, 경로, 인증, payload)은 서비스가 interface를 구현하거나 값으로 넘긴다.
- library를 바꾸면 참조하는 모든 서비스가 함께 바뀐다. 공개 class와 메서드, 설정 이름, table 컬럼은 호환을 깨지 않게 바꾼다(추가는 되고, 이름 변경과 삭제는 참조하는 서비스를 같은 PR에서 함께 고친다).
- CI는 `libs/<이름>/`이 바뀌면 그 library와, `settings.gradle.kts`에서 그것을 참조하는 서비스를 모두 돌린다.
- library의 class는 레이어 규칙 검사(`LayerRulesTest`)의 대상이 아니다. 서비스 쪽에서는 Business와 Implement가 library의 class를 쓰고, port 구현은 Data Access(`storage`)에 둔다.

`libs/outbox`(package `com.esd.outbox`)에 있는 것:

| class | 이름의 뜻 | 하는 일 |
|---|---|---|
| `OutboxStore` | store = 저장소 | table `outbox`를 SQL(`JdbcClient`)로 읽고 쓴다. `append`로 한 건을 넣는다 |
| `OutboxDeliverer` | deliver = 전달하다 | 한 건을 잠그고(후보 id를 잠금 없이 읽은 뒤 primary key로 `for update skip locked`), 보내고, 결과를 적는다. 결과에 적는 시각(`published_at`, 다음 시도 시각)은 보내기 전이 아니라 결과를 안 뒤에 읽는다([#477][issue-477]). 호출한 쪽의 transaction 안에서 실행한다 |
| `OutboxInstantDeliverer` | instant = 즉시 | `append`한 transaction이 commit된 직후 그 key를 한 번 바로 전달한다. `OutboxStore.append`가 등록하므로 서비스는 호출하지 않는다 |
| `OutboxSender` | send = 보내다 | 한 건을 밖으로 보내는 interface(port). 서비스가 구현한다. 받는 쪽의 답은 돌려주지 않는다. 결과가 필요하면 받는 쪽이 결과 이벤트를 발행한다 |
| `OutboxRelay` | relay = 이어서 전달하다 | 시도할 시각이 된 것을 한 건에 transaction 하나로 순서대로 전달한다 |
| `OutboxRelayScheduler` | schedule = 주기 실행 | `esd.outbox.interval`마다 `OutboxRelay`를 실행한다 |
| `KafkaOutboxPublisher` | publish = 발행하다 | 한 건을 Kafka topic에 발행한다. `spring-kafka`를 의존성에 더한 서비스에만 등록된다 |
| `OutboxAutoConfiguration` | auto configuration = 자동 설정 | 위 class들을 서비스의 Spring bean으로 등록한다 |
| `OutboxMessage`, `Delivery`, `OutboxBackoff` | | 한 건의 값, 시도 한 번의 결과, 재시도 간격 |

서비스가 준비할 것:

- table `outbox`를 만드는 migration(MySQL은 `review`의 `V2__create_outbox.sql`을 따른다. 순서를 지킬 단위의 column은 `message_key`다. `key`는 MySQL의 예약어다). migration은 서비스마다 버전 번호가 달라 library에 두지 않는다.
- `OutboxSender`를 구현한 bean 하나(`storage/KafkaOutboxSender`).
- 설정 `esd.outbox.enabled`, `esd.outbox.interval`. 환경 변수 이름은 서비스의 `application.yml`이 정한다(`PAYMENT_OUTBOX_*`, `REVIEW_OUTBOX_*`, `STUDIO_OUTBOX_*`, `CATALOG_OUTBOX_*`, `ORDER_OUTBOX_*`).

commit 직후의 즉시 전달([#417][issue-417]):

- 서비스는 `@Transactional` 안에서 `OutboxStore.append`만 한다. 그 transaction이 commit되면 library가 그 key에 남은 것을 넣은 순서대로 전달한다. 한 건마다 transaction 하나고, 전달하지 못하면 멈춘다. 한 번에 10건까지다.
- rollback되면 전달하지 않는다. 한 transaction에서 같은 key는 한 번만 전달한다. transaction 밖에서 넣은 것은 relay가 전달한다.
- 전달은 요청을 처리하던 thread가 아니라 library의 thread(2개, 대기열 100건)에서 한다. commit 직후의 요청 thread는 DB 연결을 아직 반납하지 않아서, 거기서 전달하면 연결을 둘 쥔 채 받는 쪽을 기다리고 동시 요청이 connection pool 크기에 이르면 멈춘다. 대기열이 가득 차면 버리고 relay에 맡긴다.
- 응답은 받는 쪽을 기다리지 않고 나간다. 응답이 나간 시점에 전달이 끝났다는 보장은 없다. 서비스가 내려갈 때는 하던 전달을 5초까지 기다린다.
- 테스트에서는 `AwaitOutboxFilter`(테스트 source에만 있다)가 즉시 전달이 끝난 뒤 응답을 내보낸다. 그래서 테스트는 응답 직후 전달 결과를 확인할 수 있다.
- 실패해도 예외를 내지 않는다. 업무 변경은 이미 commit됐고 남은 것은 relay가 전달한다. 응답은 전달 결과와 상관없다.
- `esd.outbox.enabled=false`여도 즉시 전달은 한다. 이 설정은 relay의 주기 실행만 끈다.
- 서비스가 전달을 직접 시키는 수단은 없다. 앞의 것이 전달된 뒤에만 다음 일을 할 수 있는 흐름은 만들지 않는다. `payment`의 `PayOrder`가 쓰던 `deliverNow(key)`([#418][issue-418])는 그 순서 의존을 없애면서 지웠다([#493][issue-493]).

(근거: [#401][issue-401], [#408][issue-408], [#410][issue-410], [#415][issue-415], [#417][issue-417], [#418][issue-418])

Kafka 발행([#422][issue-422], [#445][issue-445]):

- 서비스 사이의 알림 넷을 모두 HTTP에서 Kafka로 옮겼다. 결제 결과(`payment` → `order`, [#447][issue-447]), 심사의 판정 결과(`review` → `studio`, [#448][issue-448]), 심사 요청(`studio` → `review`, [#449][issue-449]), 출시 요청(`studio` → `catalog`, [#450][issue-450])이다. HTTP로 남은 것은 조회(`store`·`order` → `catalog`)와 `payment` → `order`의 결제 admission이다.
- HTTP의 응답 자리는 받는 쪽이 발행하는 결과 이벤트가 맡는다. `4xx`는 거절 이벤트(`review.review-request-rejected`, `catalog.release-rejected`), 응답 본문의 값은 완료 이벤트(`catalog.release-completed`의 `releasedAt`)다. 그래서 library의 `OutboxListener`와 `OutboxSender.send`의 반환값은 없앴다.
- 읽는 쪽(consumer)은 Presentation(`api`)에 `...Consumer`로 둔다([#454][issue-454]). `consume()`은 컨트롤러처럼 Business를 한 번 호출하기만 한다. 처리의 흐름은 Business가 보여 준다.
  - 본문은 `...Message` class로 받는다. JSON 변환은 Kafka의 message converter가 한다(`api/ConsumerConfiguration`). 컨트롤러의 `@RequestBody` 자리다.
  - 넘길지 다시 읽을지는 `api/ConsumerConfiguration`의 error handler 한 곳에서 정한다. 컨트롤러의 `ApiExceptionHandler` 자리다. 변환 실패와 거기에 등록한 업무 예외(받아들일 수 없는 입력)는 error 로그를 남기고 넘기고, 그 밖의 예외는 간격을 두고 다시 읽는다.
  - 넘기는 메시지는 dead letter topic에 보관한다([#464][issue-464]). 이름은 `<원래 topic>.dlt`다(예: `payment.payment-result.dlt`). 본문, key, header를 그대로 옮기고 원래 topic, partition, offset, 예외 이름을 header(`kafka_dlt-...`)에 더한다. 보관에 실패하면 넘기지 않고 그 메시지를 다시 읽는다.
    - 다시 처리하는 일은 자동으로 하지 않는다. 원인(받는 서비스의 버그, 두 서비스의 메시지 형식 차이)을 고쳐 배포한 뒤, dead letter topic의 메시지를 본문과 key 그대로 원래 topic에 다시 발행한다. 처리는 자연 키에 멱등하므로 이미 반영된 메시지를 다시 발행해도 된다.
    - 본문을 고쳐서 다시 발행하지 않는다. 같은 요청 id로 내용이 다른 메시지가 가면 이미 거절한 요청이 뒤늦게 처리돼 두 서비스의 상태가 갈린다([#467][issue-467]). 고쳐야 하면 보낸 서비스에서 새 id로 다시 요청한다.
    - dead letter topic에 쌓이는 것을 알리는 수단은 아직 없다. error 로그로 찾는다. 지표와 알림은 백로그다([#491][issue-491]).
  - 받을 수 없는 메시지에 답해야 하면(HTTP의 `4xx` 자리) 그것은 업무 흐름이라 Business에 둔다. 메시지의 필드를 null 가능으로 받아 Business까지 보내고, Business가 거절을 발행한다(`review`의 `ReceiveReviewRequest`, `catalog`의 `ReceiveRelease`).
    - 빠진 값만이 아니라 틀린 type도 거절하려면, 답할 대상을 가리키는 필드(요청 id) 밖의 묶음에 deserializer를 둔다([#466][issue-466]). JSON tree로 먼저 읽어 필드마다 JSON의 type을 확인하고, 다르면 null로 넘긴다. type은 엄격하게 본다. Jackson이 기본으로 바꿔 주는 값(숫자 자리의 `"3"`, 문자열 자리의 `1`)도 받지 않는다(`ReviewSnapshotMessageDeserializer`, `ReleaseSnapshotMessageDeserializer`; deserializer = JSON을 객체로 바꾸는 것). 변환은 여전히 message converter 안에서 일어나고 `consume()`은 바뀌지 않는다.
  - 처리는 자연 키에 멱등해야 한다.
- 테스트는 테스트 JVM에 띄운 embedded broker를 쓴다(`TestKafka`).
- 서비스는 `build.gradle.kts`에 `spring-kafka`를 더하고, `OutboxSender` 구현에서 종류(type)에 맞는 topic을 골라 `KafkaOutboxPublisher.publish(topic, message)`를 호출한다. broker 주소는 `spring.kafka.bootstrap-servers`다.
- topic 이름은 `<발행 서비스>.<이벤트>`다(예: `payment.payment-result`, `review.review-decided`). topic 이름은 업무라서 library에 두지 않는다.
- key는 outbox의 key다. 같은 key는 같은 partition에 들어가 넣은 순서대로 읽힌다. 값은 payload 그대로다.
- header는 `event-id`(outbox 행 id), `event-type`(종류), `occurred-at`(넣은 시각)이다. 받는 쪽은 `event-id`로 중복을 알 수 있다.
- broker가 받았다고 답할 때까지(5초) 기다린다. 받지 못하면 `OutboxUnavailableException`이라 relay가 간격을 두고 다시 발행한다. 그래서 같은 이벤트가 두 번 들어갈 수 있다(at-least-once).

### 인증과 권한

"누가 불렀는가"(인증)와 "이 경로를 써도 되는가"(권한)는 Spring Security로 한다. 직접 만들지 않는다.

| 맡는 일 | 두는 곳 |
|---|---|
| 내부 토큰을 확인해 부른 쪽과 그 역할을 Security에 알린다 | `api/InternalTokenAuthenticationFilter` |
| 경로마다 어떤 역할이 쓸 수 있는지 적는다 | `api/SecurityConfiguration` 한곳 |
| 거절한 요청에 `401`, `403`으로 답한다. 모양은 다른 오류와 같다 | `api/SecurityProblemHandler` |

- 역할의 이름은 게이트웨이가 넘긴 사용자의 요청이면 계정 타입(예: `CREATOR`), 서비스가 부를 때는 `SERVICE_` + 서비스 이름(예: `SERVICE_STUDIO`)이다.
- 컨트롤러가 요청한 계정을 알아야 하면 `@AuthenticationPrincipal`로 받는다(예: `studio`가 소유자를 확인할 때의 계정 id).
- 규칙에 적지 않은 경로는 아무도 쓰지 못한다. 경로를 더하고 규칙을 빠뜨리면 열리는 것이 아니라 막힌다. 그래서 없는 경로도 `404`가 아니라 `401`이나 `403`으로 답한다.
- 토큰이 없으면 아무도 아닌 채로 경로 규칙에 넘기고, 토큰이 틀렸으면 열린 경로라도 `401`이다.
- 세션, CSRF, 로그인 화면, 기본 사용자는 끈다. 요청마다 토큰으로 확인한다.
- 토큰의 형식과 확인 규칙은 "내부 토큰" 절 그대로다. Security는 확인한 결과를 어디에 두고 어떻게 쓰는지를 맡는다.
- `auth`, `studio`, `review`가 모두 이렇게 한다. `auth`의 가입, 로그인, 토큰 검사는 규칙에 "누구나"로 적혀 있다. `gateway`는 다르다. 밖의 액세스 토큰을 `auth`에 물어 확인하는 일이라 자기 필터로 한다.

(근거: [#340][issue-340], [#341][issue-341], [#342][issue-342])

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

## 서비스 사이의 상태 기준

서비스 사이의 전달은 비동기라 한쪽이 끝낸 일이 다른 쪽에 반영되기까지 틈이 있다. 그 틈이 정상인지 사람이 봐야 하는지를 가르는 기준이다([#473][issue-473]).

### 결제와 주문의 조합

결제 id와 주문 id로 두 서비스의 상태를 맞춰 본다. 기준 시간은 결제가 끝난 때부터 1분이다.

| `payment`의 결제 | `order`의 주문 | 판정 |
|---|---|---|
| `PAID` | 그 결제로 `PAID` | 정상 |
| `PAID` | 그 결제로 `PAYMENT_PROCESSING` | 반영 대기. 기준 시간 안이면 정상, 넘으면 불일치 |
| `PAID` | 그 밖 | 불일치. 기다려도 풀리지 않는다 |
| `CANCELED` | `PENDING`, `EXPIRED`, 다른 결제의 몫(다시 결제해 새 결제가 대신한 주문 포함), 없는 주문 | 정상 |
| `CANCELED` | 그 결제로 `PAYMENT_PROCESSING` | 반영 대기. 기준 시간 안이면 정상, 넘으면 불일치 |
| `CANCELED` | 그 결제로 `PAID` | 불일치. 기다려도 풀리지 않는다 |
| `PROCESSING` | `PENDING`, 그 결제로 `PAYMENT_PROCESSING` | 진행 중. `PAYMENT_STALE_AFTER`(기본 5분) 뒤에 자동으로 취소된다 |

- broker에 닿지 못하는 동안에는 반영 대기가 기준 시간을 넘는다. relay의 재시도 간격이 5분까지 늘기 때문이다. 그때는 불일치로 잡히는 것이 맞다. 원인이 broker라는 것은 미발행 outbox 행의 `attempts`로 안다.
- 두 서비스의 상태를 주기적으로 비교하는 코드는 아직 없다. 지표(Micrometer)와 `/actuator/prometheus`, 알림 조건도 아직 없고 백로그다([#491][issue-491]). 재처리 절차의 문서도 백로그다. 지금은 error 로그로 본다.

### 따로 본 것

- admission 호출 동안의 DB 연결(PAY-005): `payment`는 `order`의 답을 기다리는 동안(상한 5초) 결제 행의 잠금과 DB 연결 하나를 쥔다. 병목인지는 연결 pool의 수치(쓰는 중인 연결, 기다리는 thread)를 본 뒤에 판단한다. 아직 측정값이 없고, 지표를 여는 일은 백로그다([#491][issue-491]).
- 메시지 추적(PAY-006): 메시지의 header에 `event-id`(outbox 행 id), `event-type`, `occurred-at`이 이미 있고 key는 업무 id(주문 id 등)다. 이것으로 outbox 행, topic의 메시지, 받는 쪽의 로그를 이을 수 있다. 형식의 버전(`eventVersion`)은 없다. 버전을 두는 일은 메시지 계약을 다루는 [#462][issue-462]에서 정한다.

## 서비스를 함께 띄우는 테스트

`e2e/`는 서비스 둘 이상을 실제로 띄워 함께 검증하는 테스트의 독립 빌드다(e2e = end to end, 끝에서 끝까지). 서비스의 테스트는 상대 서비스를 가짜로 대신한다. 그래서 두 서비스가 서로 다른 시점에 끝내는 일(결제 확정, Kafka 발행, 주문 반영)이 실제로 맞물리는지는 볼 수 없다([#472][issue-472]).

- 서비스의 코드를 참조하지 않는다. `payment`와 `order`의 실행 jar(`bootJar`)를 만들어 각각 프로세스로 띄우고, 운영과 같이 환경 변수로 설정한다. 두 서비스는 `application.yml`과 `db/migration`의 경로가 같아서 한 JVM에 함께 띄울 수 없다.
- 띄우는 것: MySQL 하나(Docker 컨테이너, database는 서비스마다 하나), Kafka broker 하나(embedded), `order` 한 프로세스, `payment` 두 프로세스. `gateway`, `auth`, `catalog`는 띄우지 않는다. 내부 토큰은 테스트가 서명하고, `catalog`는 가짜 서버가 대신한다.
- `payment`는 `order`를 proxy(`OrderProxy`)를 거쳐 호출한다. proxy가 `order`의 답을 버리거나 늦춰서 "`order`는 처리했는데 `payment`는 답을 못 받았다"를 만든다. 두 서비스의 코드는 바꾸지 않는다.
- 고정된 시간만큼 기다리지 않는다. 제한 시간(30초) 안에서 최종 상태를 반복해 확인하고(`eventually`), 시간이 지나면 주문, 결제, outbox, 원장, topic의 내용을 함께 출력하고 실패한다. 서비스의 로그는 `e2e/build/service-logs/`에 남는다. CI에서 실패하면 이 로그와 테스트 보고서를 그 실행의 artifact(`test-logs-*`)로 7일 동안 둔다.
- 확인하는 것(`PaymentOrderTest`)
  - 결제하면 결제와 주문이 모두 `PAID`가 되고, 같은 결과를 다시 받아도(메시지 재발행, 결제 재요청) 차감은 한 건이다.
  - 잔액이 부족하면 차감 없이 결제가 취소되고 주문은 `PENDING`으로 돌아와 다시 결제할 수 있다.
  - 잔액 부족으로 취소된 뒤 주문이 `PENDING`으로 돌아오기를 기다리지 않고 바로 다시 결제해도 결제된다.
  - `order`의 답을 못 받아 끊긴 결제는 차감 없이 취소되고, 주문은 `PENDING`으로 돌아온 뒤 기한이 지나면 `EXPIRED`가 된다.
  - 처리 중인 결제는 기준 시간이 지나도 취소되지 않고 `PAID`로 끝난다.
  - `payment` 인스턴스가 둘이어도 끊긴 결제는 한 번만 취소된다.
- 기다릴 수 없는 시간은 줄였다. 끊긴 결제의 기준 시간(`PAYMENT_STALE_AFTER`)은 2초로 띄우고, 주문의 결제 가능 시간(30분)은 테스트가 DB의 만료 시각을 과거로 옮겨 대신한다.

```bash
cd e2e
./gradlew test   # payment와 order의 bootJar를 먼저 만든다. Docker가 필요하다
```

CI는 `e2e/`, `payment/`, `order/`, `libs/outbox/`가 바뀌면 이 테스트를 실행한다.

## 문서

결정과 그 근거는 이슈와 PR에 기록한다. [이슈 목록][issues]에서 볼 수 있다.

[issue-1]: https://github.com/tlswltjq/esd/issues/1
[issue-4]: https://github.com/tlswltjq/esd/issues/4
[issue-7]: https://github.com/tlswltjq/esd/issues/7
[issue-9]: https://github.com/tlswltjq/esd/issues/9
[issue-306]: https://github.com/tlswltjq/esd-platform/issues/306
[issue-308]: https://github.com/tlswltjq/esd-platform/issues/308
[issue-324]: https://github.com/tlswltjq/esd-platform/issues/324
[issue-326]: https://github.com/tlswltjq/esd-platform/issues/326
[issue-329]: https://github.com/tlswltjq/esd-platform/issues/329
[issue-330]: https://github.com/tlswltjq/esd-platform/issues/330
[issue-321]: https://github.com/tlswltjq/esd-platform/issues/321
[issue-331]: https://github.com/tlswltjq/esd-platform/issues/331
[issue-332]: https://github.com/tlswltjq/esd-platform/issues/332
[issue-333]: https://github.com/tlswltjq/esd-platform/issues/333
[issue-334]: https://github.com/tlswltjq/esd-platform/issues/334
[issue-335]: https://github.com/tlswltjq/esd-platform/issues/335
[issue-352]: https://github.com/tlswltjq/esd-platform/issues/352
[issue-364]: https://github.com/tlswltjq/esd-platform/issues/364
[issue-367]: https://github.com/tlswltjq/esd-platform/issues/367
[issue-368]: https://github.com/tlswltjq/esd-platform/issues/368
[issue-369]: https://github.com/tlswltjq/esd-platform/issues/369
[issue-374]: https://github.com/tlswltjq/esd-platform/issues/374
[issue-376]: https://github.com/tlswltjq/esd-platform/issues/376
[issue-377]: https://github.com/tlswltjq/esd-platform/issues/377
[issue-378]: https://github.com/tlswltjq/esd-platform/issues/378
[issue-385]: https://github.com/tlswltjq/esd-platform/issues/385
[issue-387]: https://github.com/tlswltjq/esd-platform/issues/387
[issue-390]: https://github.com/tlswltjq/esd-platform/issues/390
[issue-391]: https://github.com/tlswltjq/esd-platform/issues/391
[issue-392]: https://github.com/tlswltjq/esd-platform/issues/392
[issue-393]: https://github.com/tlswltjq/esd-platform/issues/393
[issue-394]: https://github.com/tlswltjq/esd-platform/issues/394
[issue-401]: https://github.com/tlswltjq/esd-platform/issues/401
[issue-407]: https://github.com/tlswltjq/esd-platform/issues/407
[issue-408]: https://github.com/tlswltjq/esd-platform/issues/408
[issue-409]: https://github.com/tlswltjq/esd-platform/issues/409
[issue-410]: https://github.com/tlswltjq/esd-platform/issues/410
[issue-415]: https://github.com/tlswltjq/esd-platform/issues/415
[issue-417]: https://github.com/tlswltjq/esd-platform/issues/417
[issue-418]: https://github.com/tlswltjq/esd-platform/issues/418
[issue-419]: https://github.com/tlswltjq/esd-platform/issues/419
[issue-420]: https://github.com/tlswltjq/esd-platform/issues/420
[issue-323]: https://github.com/tlswltjq/esd-platform/issues/323
[issue-357]: https://github.com/tlswltjq/esd-platform/issues/357
[issue-355]: https://github.com/tlswltjq/esd-platform/issues/355
[issue-356]: https://github.com/tlswltjq/esd-platform/issues/356
[issue-340]: https://github.com/tlswltjq/esd-platform/issues/340
[issue-341]: https://github.com/tlswltjq/esd-platform/issues/341
[issue-342]: https://github.com/tlswltjq/esd-platform/issues/342
[issue-440]: https://github.com/tlswltjq/esd-platform/issues/440
[issue-422]: https://github.com/tlswltjq/esd-platform/issues/422
[issue-445]: https://github.com/tlswltjq/esd-platform/issues/445
[issue-447]: https://github.com/tlswltjq/esd-platform/issues/447
[issue-448]: https://github.com/tlswltjq/esd-platform/issues/448
[issue-449]: https://github.com/tlswltjq/esd-platform/issues/449
[issue-450]: https://github.com/tlswltjq/esd-platform/issues/450
[issue-454]: https://github.com/tlswltjq/esd-platform/issues/454
[issue-461]: https://github.com/tlswltjq/esd-platform/issues/461
[issue-463]: https://github.com/tlswltjq/esd-platform/issues/463
[issue-464]: https://github.com/tlswltjq/esd-platform/issues/464
[issue-465]: https://github.com/tlswltjq/esd-platform/issues/465
[issue-457]: https://github.com/tlswltjq/esd-platform/issues/457
[issue-466]: https://github.com/tlswltjq/esd-platform/issues/466
[issue-471]: https://github.com/tlswltjq/esd-platform/issues/471
[issue-462]: https://github.com/tlswltjq/esd-platform/issues/462
[issue-472]: https://github.com/tlswltjq/esd-platform/issues/472
[issue-473]: https://github.com/tlswltjq/esd-platform/issues/473
[issue-474]: https://github.com/tlswltjq/esd-platform/issues/474
[issue-491]: https://github.com/tlswltjq/esd-platform/issues/491
[issue-476]: https://github.com/tlswltjq/esd-platform/issues/476
[issue-477]: https://github.com/tlswltjq/esd-platform/issues/477
[issue-482]: https://github.com/tlswltjq/esd-platform/issues/482
[issue-467]: https://github.com/tlswltjq/esd-platform/issues/467
[issue-493]: https://github.com/tlswltjq/esd-platform/issues/493
[issue-517]: https://github.com/tlswltjq/esd-platform/issues/517
[issue-518]: https://github.com/tlswltjq/esd-platform/issues/518
[issue-495]: https://github.com/tlswltjq/esd-platform/issues/495
[issue-497]: https://github.com/tlswltjq/esd-platform/issues/497
[issue-492]: https://github.com/tlswltjq/esd-platform/issues/492
[issue-509]: https://github.com/tlswltjq/esd-platform/issues/509
[issue-522]: https://github.com/tlswltjq/esd-platform/issues/522
[issue-526]: https://github.com/tlswltjq/esd-platform/issues/526
[issue-527]: https://github.com/tlswltjq/esd-platform/issues/527
[issue-523]: https://github.com/tlswltjq/esd-platform/issues/523
[issue-528]: https://github.com/tlswltjq/esd-platform/issues/528
[issue-529]: https://github.com/tlswltjq/esd-platform/issues/529
[issue-530]: https://github.com/tlswltjq/esd-platform/issues/530
[issue-531]: https://github.com/tlswltjq/esd-platform/issues/531
[issue-535]: https://github.com/tlswltjq/esd-platform/issues/535
[issues]: https://github.com/tlswltjq/esd/issues?q=is%3Aissue
