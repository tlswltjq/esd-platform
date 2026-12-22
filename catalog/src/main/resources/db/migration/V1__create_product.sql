-- 상품. 상품 코드마다 행 하나다. 내용은 가장 높은 버전의 출시로 교체된다.
create table product (
    product_code      varchar(50)  not null,
    -- studio의 프로젝트와 소유자. studio의 테이블을 가리키는 외래 키는 없다.
    project_id        varchar(36)  not null,
    owner_id          varchar(36)  not null,
    content_version   bigint       not null,
    title             varchar(200) not null,
    -- 출시한 내용(JSON). 본문이 100,000자까지라 text(64KB)에 들어가지 않는다.
    snapshot          mediumtext   not null,
    first_released_at datetime(6)  not null,
    -- 지금 내용을 출시한 시각.
    released_at       datetime(6)  not null,
    constraint pk_product primary key (product_code)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
