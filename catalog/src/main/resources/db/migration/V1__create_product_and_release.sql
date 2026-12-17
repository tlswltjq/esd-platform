-- 상품. 상품 코드마다 행 하나다. 내용은 가장 높은 버전의 출시로 교체된다.
create table product (
    product_code      varchar(50)  primary key,
    -- studio의 프로젝트와 소유자. studio의 테이블을 가리키는 외래 키는 없다.
    project_id        varchar(36)  not null,
    owner_id          varchar(36)  not null,
    content_version   bigint       not null,
    title             varchar(200) not null,
    -- 출시한 내용(JSON).
    snapshot          text         not null,
    first_released_at timestamptz  not null,
    -- 지금 내용을 출시한 시각.
    released_at       timestamptz  not null
);

-- 출시 이력. studio의 출시 요청 하나에 행 하나다. 같은 요청의 재시도를 걸러 낸다.
create table release (
    -- studio가 만든 출시 요청 id를 그대로 쓴다.
    id              varchar(36) primary key,
    project_id      varchar(36) not null,
    product_code    varchar(50) not null,
    content_version bigint      not null,
    released_at     timestamptz not null
);
