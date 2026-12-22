-- 구매분. 결제된 주문 하나가 한 행이다. 보관함에 있다가(STORED) 구매자가 등록하면 보유권이 된다(REGISTERED).
-- 문자열은 byte 그대로 비교한다(utf8mb4_0900_bin). 시각은 모두 UTC다.
create table license (
    -- 앱이 만든 값("lic_" + 16진수 32자).
    id              varchar(36)  not null,
    -- auth의 계정 id. 다른 서비스의 값이라 외래 키가 없다.
    buyer_id        varchar(36)  not null,
    -- 아래 셋은 주문에 저장돼 있던 구매 시점의 값이다. 이후 상품이 바뀌어도 그대로 둔다.
    -- content_version은 기록이다. 이후 버전도 같은 보유권으로 받는다.
    product_code    varchar(50)  not null,
    title           varchar(200) not null,
    content_version bigint       not null,
    -- 이 구매분을 만든 order의 주문 id("ord_" + 16진수 32자). 다른 서비스의 값이라 외래 키가 없다.
    order_id        varchar(36)  not null,
    --   STORED -> REGISTERED
    status          varchar(20)  not null,
    -- license가 이 구매분을 저장한 시각.
    acquired_at     datetime(6)  not null,
    -- 구매자가 등록한 시각. 등록하기 전에는 없다.
    registered_at   datetime(6),
    -- 등록된 구매분이면 1, 아니면 null이다. status에서 DB가 계산한다. 아래 유일 제약에만 쓴다.
    registered      tinyint generated always as (if(status = 'REGISTERED', 1, null)) virtual,
    constraint pk_license primary key (id),
    -- 주문 하나에 구매분은 하나다. 같은 결제 완료를 다시 받아도 하나만 남는다.
    constraint uq_license_order unique (order_id),
    -- 구매자는 상품 하나에 등록된 구매분을 하나만 가진다. 같은 게임을 다시 산 구매분은 보관함에 남는다.
    -- MySQL에는 조건이 붙은 유일 제약이 없어 registered를 넣어 건다. null은 서로 겹치지 않아 보관함의 구매분은 여럿일 수 있다.
    constraint uq_license_registered unique (buyer_id, product_code, registered),
    constraint ck_license_status check (status in ('STORED', 'REGISTERED')),
    constraint ck_license_registered_at check ((status = 'REGISTERED') = (registered_at is not null))
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
