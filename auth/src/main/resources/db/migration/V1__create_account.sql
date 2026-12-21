-- 계정. 문자열은 byte 그대로 비교한다(utf8mb4_0900_bin). 대소문자가 다르면 다른 값이다.
create table account (
    -- 앱이 만든 값("usr_" + 16진수 32자). 다른 서비스가 이 값을 저장한다.
    id            varchar(36)  not null,
    -- 사람이 로그인할 때 치는 값.
    login_id      varchar(20)  not null,
    -- 계정 타입. 가입 API로는 REVIEWER를 고를 수 없다. 그 규칙은 앱이 지킨다(SignupInputValidator).
    type          varchar(20)  not null,
    -- 소문자로 정규화한 이메일. 길이 상한은 가입 검증과 같다.
    email         varchar(254) not null,
    -- BCrypt 해시(60자). 평문 비밀번호는 저장하지 않는다.
    password_hash varchar(100) not null,
    -- 시각은 모두 UTC다.
    created_at    datetime(6)  not null,
    constraint pk_account primary key (id),
    -- 로그인 아이디는 전체에서 유일하다. 동시에 같은 아이디로 가입하는 경우의 최종 방어선.
    constraint uq_account_login_id unique (login_id),
    -- 이메일은 같은 타입 안에서만 유일하다.
    constraint uq_account_type_email unique (type, email),
    constraint ck_account_type check (type in ('MEMBER', 'CREATOR', 'REVIEWER'))
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
