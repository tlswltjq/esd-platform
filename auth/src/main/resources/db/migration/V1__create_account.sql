create table account (
    id            bigint generated always as identity primary key,
    -- 소문자로 정규화한 이메일. 길이 상한은 가입 검증과 같다.
    email         varchar(254) not null,
    -- BCrypt 해시(60자). 평문 비밀번호는 저장하지 않는다.
    password_hash varchar(100) not null,
    created_at    timestamptz  not null,
    -- 동시에 같은 이메일로 가입하는 경우의 최종 방어선.
    constraint uq_account_email unique (email)
);
