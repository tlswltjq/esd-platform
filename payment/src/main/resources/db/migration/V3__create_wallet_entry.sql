-- 원장. 잔액이 바뀔 때마다 한 줄을 넣는다. 고치거나 지우지 않는다.
-- 충전은 멱등 키(request_id)를, 결제(차감)는 결제 id(payment_id)를 가진다.
create table wallet_entry (
    -- 앱이 만든 값("wle_" + 16진수 32자).
    id            varchar(36) not null,
    account_id    varchar(36) not null,
    type          varchar(20) not null,
    -- 바뀐 금액. 항상 양수이고, 늘었는지 줄었는지는 type이 말한다.
    amount        bigint      not null,
    -- 이 줄을 반영한 뒤의 잔액.
    balance_after bigint      not null,
    -- 충전 요청의 멱등 키(소문자 UUID). 결제에는 없다.
    request_id    varchar(36),
    -- 차감한 결제. 충전에는 없다.
    payment_id    varchar(36),
    created_at    datetime(6) not null,
    constraint pk_wallet_entry primary key (id),
    constraint fk_wallet_entry_wallet foreign key (account_id) references wallet (account_id),
    constraint fk_wallet_entry_payment foreign key (payment_id) references payment (id),
    -- 계정의 멱등 키 하나에 충전은 하나다. 멱등 키로 찾는 조회도 이 인덱스를 쓴다.
    constraint uq_wallet_entry_account_request unique (account_id, request_id),
    -- 결제 하나에 차감은 하나다.
    constraint uq_wallet_entry_payment unique (payment_id),
    constraint ck_wallet_entry_type check (
        (type = 'CHARGE' and request_id is not null and payment_id is null)
        or (type = 'PAYMENT' and payment_id is not null and request_id is null)
    ),
    constraint ck_wallet_entry_amount check (amount > 0),
    constraint ck_wallet_entry_balance_after check (balance_after >= 0)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
