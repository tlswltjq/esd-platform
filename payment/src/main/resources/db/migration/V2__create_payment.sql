-- 주문 결제. 결제 시도 하나에 한 행이다.
create table payment (
    -- 앱이 만든 값("pay_" + 16진수 32자). order에도 같은 값이 저장된다.
    id          varchar(36) primary key,
    -- order의 주문 id. 다른 서비스의 값이라 외래 키가 없다.
    order_id    varchar(36) not null,
    -- 결제를 요청한 계정(auth의 계정 id).
    account_id  varchar(36) not null,
    -- 결제 수단. 지금은 재화(WALLET)뿐이다.
    method      varchar(20) not null,
    -- order가 알려 준 결제 금액. order의 답을 받기 전에는 비어 있다.
    amount      bigint,
    currency    varchar(3),
    status      varchar(20) not null,
    -- 결과(PAID, CANCELED)를 order에 전달했는가. false로 남은 결제는 다음 요청 때 다시 전달한다.
    result_sent boolean     not null,
    created_at  timestamptz not null,
    paid_at     timestamptz,
    constraint ck_payment_method check (method in ('WALLET')),
    constraint ck_payment_status check (status in ('PROCESSING', 'PAID', 'CANCELED')),
    constraint ck_payment_amount check (amount is null or amount > 0),
    constraint ck_payment_paid check (status <> 'PAID' or (amount is not null and currency is not null and paid_at is not null))
);

-- 주문 하나에 취소되지 않은 결제는 하나다. 취소된 결제(잔액 부족 등)는 남기고, 재시도는 새 행으로 한다.
create unique index uq_payment_order_active on payment (order_id) where status <> 'CANCELED';
-- 전달하지 못한 취소를 주문으로 찾는다.
create index ix_payment_order_unsent on payment (order_id) where status = 'CANCELED' and not result_sent;

-- 원장에 결제(차감)를 더한다. 충전은 멱등 키(request_id)를, 결제는 결제 id(payment_id)를 가진다.
alter table wallet_entry alter column request_id drop not null;
alter table wallet_entry add column payment_id varchar(36) references payment (id);
alter table wallet_entry drop constraint ck_wallet_entry_type;
alter table wallet_entry add constraint ck_wallet_entry_type check (
    (type = 'CHARGE' and request_id is not null and payment_id is null)
    or (type = 'PAYMENT' and payment_id is not null and request_id is null)
);
-- 결제 하나에 차감은 하나다.
create unique index uq_wallet_entry_payment on wallet_entry (payment_id);
