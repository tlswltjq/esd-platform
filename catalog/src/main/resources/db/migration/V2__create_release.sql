-- 출시 이력. studio의 출시 요청 하나에 행 하나다. 같은 요청의 재시도를 걸러 낸다.
-- release는 MySQL의 예약어(release savepoint)라 SQL에서는 backtick으로 감싼다.
create table `release` (
    -- studio가 만든 출시 요청 id를 그대로 쓴다.
    id              varchar(36) not null,
    project_id      varchar(36) not null,
    product_code    varchar(50) not null,
    content_version bigint      not null,
    released_at     datetime(6) not null,
    constraint pk_release primary key (id)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
