-- catalog 상품의 조회용 사본. 정본은 catalog다. store는 값을 만들지 않고 catalog의 응답을 그대로 옮긴다.
-- 문자열은 byte 그대로 비교한다(utf8mb4_0900_bin). 시각은 모두 UTC다.
create table product (
    product_code      varchar(50)   not null,
    -- catalog 상품의 버전. 사본의 신구는 이 값으로만 판정한다.
    content_version   bigint        not null,
    title             varchar(200)  not null,
    short_description varchar(500)  not null,
    thumbnail_url     varchar(1000),
    video_url         varchar(1000),
    -- 본문. MySQL의 text는 64KB까지라 mediumtext(16MB)로 둔다.
    content           mediumtext    not null,
    price             bigint        not null,
    currency          varchar(3)    not null,
    -- 장르 코드를 쉼표로 이은 값. 예: "ACTION,RPG".
    genres            varchar(100)  not null,
    build_version     varchar(100)  not null,
    -- catalog의 최초 출시 시각과 지금 내용의 출시 시각.
    first_released_at datetime(6)   not null,
    released_at       datetime(6)   not null,
    -- store가 이 내용을 반영한 시각.
    synced_at         datetime(6)   not null,
    constraint pk_product primary key (product_code),
    -- 목록의 정렬(최근 출시 순, 가격 순). 마지막 키는 상품 코드다.
    index ix_product_first_released (first_released_at desc, product_code),
    index ix_product_price (price, product_code)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
