-- catalog 상품의 조회용 사본. 정본은 catalog다. store는 값을 만들지 않고 catalog의 응답을 그대로 옮긴다.
create table store_product (
    product_code      varchar(50)   primary key,
    -- catalog 상품의 버전. 사본의 신구는 이 값으로만 판정한다.
    content_version   bigint        not null,
    title             varchar(200)  not null,
    short_description varchar(500)  not null,
    thumbnail_url     varchar(1000),
    video_url         varchar(1000),
    content           text          not null,
    price             bigint        not null,
    currency          varchar(3)    not null,
    -- 장르 코드를 쉼표로 이은 값. 예: "ACTION,RPG".
    genres            varchar(100)  not null,
    build_version     varchar(100)  not null,
    -- catalog의 최초 출시 시각과 지금 내용의 출시 시각.
    first_released_at timestamptz   not null,
    released_at       timestamptz   not null,
    -- store가 이 내용을 반영한 시각.
    synced_at         timestamptz   not null
);
