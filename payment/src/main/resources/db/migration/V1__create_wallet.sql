-- 재화(캐시)의 잔액. 계정 하나에 한 행이다. 1 캐시는 1원이다.
create table wallet (
    -- auth의 계정 id. 다른 서비스의 값이라 외래 키가 없다.
    account_id varchar(36) not null,
    balance    bigint      not null,
    updated_at datetime(6) not null,
    constraint pk_wallet primary key (account_id),
    -- 잔액은 음수가 되지 않는다. 앱의 검사를 지나친 차감의 최종 방어선이다.
    constraint ck_wallet_balance check (balance >= 0)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
