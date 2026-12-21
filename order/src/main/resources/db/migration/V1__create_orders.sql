-- 주문. 구매자가 상품 하나를 그 시점의 버전과 가격으로 사겠다고 한 기록이다.
-- table 이름은 orders다. order가 SQL 예약어라서다.
-- 문자열은 byte 그대로 비교한다(utf8mb4_0900_bin). 시각은 모두 UTC다.
create table orders (
    -- 앱이 만든 값("ord_" + 16진수 32자).
    id              varchar(36)  not null,
    -- auth의 계정 id. 다른 서비스의 값이라 외래 키가 없다.
    buyer_id        varchar(36)  not null,
    -- 구매자가 만든 멱등 키(소문자 UUID).
    request_id      varchar(36)  not null,
    -- 아래 넷은 주문할 때 catalog에서 읽은 값이다. 이후 상품이 바뀌어도 그대로 둔다.
    product_code    varchar(50)  not null,
    title           varchar(200) not null,
    content_version bigint       not null,
    amount          bigint       not null,
    currency        varchar(3)   not null,
    --   PENDING -> PAYMENT_PROCESSING -> PAID | FAILED, PAYMENT_PROCESSING -> PENDING(결제 취소), PENDING -> EXPIRED
    status          varchar(20)  not null,
    created_at      datetime(6)  not null,
    -- 이 시각까지 결제할 수 있다.
    expires_at      datetime(6)  not null,
    -- 이 주문을 결제 중이거나 결제를 끝낸 payment의 결제 id("pay_" + 16진수 32자). 다른 서비스의 값이라 외래 키가 없다.
    -- 결제가 취소돼 PENDING으로 돌아가면 다시 비운다.
    payment_id      varchar(36),
    constraint pk_orders primary key (id),
    -- 구매자의 멱등 키 하나에 주문은 하나다. 동시에 온 같은 요청의 최종 방어선이고, 멱등 키로 찾는 조회도 이 인덱스를 쓴다.
    constraint uq_orders_buyer_request unique (buyer_id, request_id),
    constraint ck_orders_status check (status in ('PENDING', 'PAYMENT_PROCESSING', 'PAID', 'FAILED', 'EXPIRED')),
    constraint ck_orders_amount check (amount > 0),
    constraint ck_orders_payment check (status in ('PENDING', 'EXPIRED') or payment_id is not null),
    -- 내 주문 목록(구매자별 최근 순)이 쓰는 인덱스. 생성 시각이 같으면 id 역순이다.
    index ix_orders_buyer_created (buyer_id, created_at desc, id desc),
    -- 만료 처리(만료 시각이 지난 PENDING 주문 찾기)가 쓰는 인덱스.
    -- MySQL에는 조건이 붙은 index가 없어 상태를 앞에 둔다.
    index ix_orders_status_expires (status, expires_at)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
