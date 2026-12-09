-- 로그인하면 발급하는 액세스 토큰. 토큰 원문은 저장하지 않고 SHA-256 해시(16진수 64자)만 둔다.
create table access_token (
    id         bigint generated always as identity primary key,
    token_hash char(64)    not null,
    account_id bigint      not null,
    expires_at timestamptz not null,
    created_at timestamptz not null,
    constraint uq_access_token_hash unique (token_hash),
    constraint fk_access_token_account foreign key (account_id) references account (id)
);
