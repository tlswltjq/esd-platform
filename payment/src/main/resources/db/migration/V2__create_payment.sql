-- 주문 결제. 결제 시도 하나에 한 행이다.
create table payment (
    -- 앱이 만든 값("pay_" + 16진수 32자). order에도 같은 값이 저장된다.
    id          varchar(36) not null,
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
    created_at  datetime(6) not null,
    paid_at     datetime(6),
    -- 취소되지 않았으면 1, CANCELED면 null. 아래 유일 제약에 쓴다. 앱은 이 column을 읽거나 쓰지 않는다.
    active      tinyint generated always as (if(status <> 'CANCELED', 1, null)) virtual,
    constraint pk_payment primary key (id),
    constraint ck_payment_method check (method in ('WALLET')),
    constraint ck_payment_status check (status in ('PROCESSING', 'PAID', 'CANCELED')),
    constraint ck_payment_amount check (amount is null or amount > 0),
    constraint ck_payment_paid check (status <> 'PAID' or (amount is not null and currency is not null and paid_at is not null)),
    -- 주문과 계정마다 취소되지 않은 결제는 하나다(#463). 취소된 결제(잔액 부족 등)는 남기고, 재시도는 새 행으로 한다.
    -- 주문마다 하나가 아닌 까닭: 결제 행은 구매자를 확인하기(order의 admission) 전에 만들어져서,
    -- 다른 계정이 남의 주문 id로 만든 결제가 실제 구매자의 결제를 막으면 안 된다. 주문이 두 번 결제되지는 않는다. order가 주문 하나에 결제 id 하나만 받아들인다.
    -- MySQL에는 조건이 붙은 유일 제약이 없어 active를 넣어 건다. null은 서로 겹치지 않는다.
    constraint uq_payment_order_account_active unique (order_id, account_id, active),
    -- 오래된 PROCESSING 결제를 만든 순서로 찾는다(StalePaymentScheduler).
    index ix_payment_processing (status, created_at),
    -- 그 계정이 그 주문에 만든 결제를 만든 순서로 찾는다(#493). 가장 최근에 취소된 결제를 찾는 데 쓴다(OrderAdmissionRequester).
    index ix_payment_order_account (order_id, account_id, created_at)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
