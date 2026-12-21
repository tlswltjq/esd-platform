-- 로그인하면 발급하는 액세스 토큰. 토큰 원문은 저장하지 않고 SHA-256 해시(16진수 64자)만 둔다.
create table access_token (
    -- DB가 번호를 매긴다.
    id         bigint      not null auto_increment,
    token_hash char(64)    not null,
    account_id varchar(36) not null,
    expires_at datetime(6) not null,
    created_at datetime(6) not null,
    constraint pk_access_token primary key (id),
    constraint uq_access_token_hash unique (token_hash),
    constraint fk_access_token_account foreign key (account_id) references account (id)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
