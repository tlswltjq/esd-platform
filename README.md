# esd

게임 등록·심사·출시, 구매·결제, 보유권·다운로드, 정산을 다루는 게임 스토어 백엔드를 바탕부터 단계별로 다시 구현한다.
원본은 [esd-platform](https://github.com/tlswltjq/esd-platform)이다. 도메인은 유지하고, 기술과 구조는 단계마다 이유를 대고 정한다.

## 구성

서비스마다 폴더 하나, 폴더마다 독립 Gradle 빌드다. 서비스 사이에 코드를 공유하지 않는다.

| 폴더 | 서비스 | 포트 | 상태 |
|---|---|---|---|
| `auth/` | 계정·역할·로그인 | 8091 | 0단계: 빈 앱 |

## 실행

```bash
cd auth
./gradlew build      # 컴파일과 테스트
./gradlew bootRun    # 기동
curl localhost:8091/actuator/health
```

JDK 21이 없으면 Gradle이 내려받는다.

## 코드 규칙

한 서비스 안의 코드는 세 패키지로 나누고, 의존은 위에서 아래로만 흐른다.

| 패키지 | 담는 것 | 참조할 수 있는 것 |
|---|---|---|
| `web` | 컨트롤러, 요청·응답 타입 | `service` |
| `service` | 업무 처리 | `domain` |
| `domain` | 엔티티, 리포지토리 | 없음 |

- 다른 서비스를 부르는 호출만 인터페이스로 분리한다. 인터페이스는 `service`에, 구현은 `client`에 둔다. `client`는 다른 서비스를 처음 부를 때 만든다.
- DB, 파일 저장소, 메일은 인터페이스 없이 직접 쓴다.
- 이 규칙은 ArchUnit으로 검사한다. 검사는 첫 업무 코드와 함께 넣는다.

근거와 논의는 [이슈 #1](https://github.com/tlswltjq/esd/issues/1)에 있다.

## 문서

- [결정 기록](docs/decisions.md): 무엇을 왜 골랐고 무엇을 버렸나
- [단계 기록](docs/steps/): 단계마다 만든 것과 읽는 순서
