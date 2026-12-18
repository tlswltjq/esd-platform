-- 주문. 구매자가 상품 하나를 그 시점의 버전과 가격으로 사겠다고 한 기록이다.
-- table 이름은 orders다. order가 SQL 예약어라서다.
create table orders (
    -- 앱이 만든 값("ord_" + 16진수 32자).
    id              varchar(36)  primary key,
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
    status          varchar(20)  not null,
    created_at      timestamptz  not null,
    -- 이 시각까지 결제할 수 있다.
    expires_at      timestamptz  not null,
    -- 구매자의 멱등 키 하나에 주문은 하나다. 동시에 온 같은 요청의 최종 방어선이고, 멱등 키로 찾는 조회도 이 인덱스를 쓴다.
    constraint uq_orders_buyer_request unique (buyer_id, request_id),
    constraint ck_orders_status check (status in ('PENDING')),
    constraint ck_orders_amount check (amount > 0)
);
