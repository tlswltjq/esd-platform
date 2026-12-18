-- 재화(캐시)의 잔액. 계정 하나에 한 행이다. 1 캐시는 1원이다.
create table wallet (
    -- auth의 계정 id. 다른 서비스의 값이라 외래 키가 없다.
    account_id varchar(36) primary key,
    balance    bigint      not null,
    updated_at timestamptz not null,
    -- 잔액은 음수가 되지 않는다. 앱의 검사를 지나친 차감의 최종 방어선이다.
    constraint ck_wallet_balance check (balance >= 0)
);

-- 원장. 잔액이 바뀔 때마다 한 줄을 넣는다. 고치거나 지우지 않는다.
create table wallet_entry (
    -- 앱이 만든 값("wle_" + 16진수 32자).
    id            varchar(36) primary key,
    account_id    varchar(36) not null references wallet (account_id),
    type          varchar(20) not null,
    -- 바뀐 금액. 항상 양수이고, 늘었는지 줄었는지는 type이 말한다.
    amount        bigint      not null,
    -- 이 줄을 반영한 뒤의 잔액.
    balance_after bigint      not null,
    -- 충전 요청의 멱등 키(소문자 UUID).
    request_id    varchar(36) not null,
    created_at    timestamptz not null,
    -- 계정의 멱등 키 하나에 충전은 하나다. 멱등 키로 찾는 조회도 이 인덱스를 쓴다.
    constraint uq_wallet_entry_account_request unique (account_id, request_id),
    constraint ck_wallet_entry_type check (type in ('CHARGE')),
    constraint ck_wallet_entry_amount check (amount > 0),
    constraint ck_wallet_entry_balance_after check (balance_after >= 0)
);
