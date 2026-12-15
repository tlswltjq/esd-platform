-- 심사. studio의 심사 요청 하나에 행 하나다.
create table review (
    -- studio가 만든 심사 요청 id를 그대로 쓴다.
    id              varchar(36)  primary key,
    -- 아래 넷은 목록에서 보이고 찾을 값이라 스냅샷에서 꺼내 따로 둔다. studio의 테이블을 가리키는 외래 키는 없다.
    project_id      varchar(36)  not null,
    product_code    varchar(50)  not null,
    owner_id        varchar(36)  not null,
    content_version bigint       not null,
    title           varchar(200) not null,
    -- 요청 시점의 프로젝트 내용(JSON).
    snapshot        text         not null,
    -- 지금은 REQUESTED뿐이다. 승인과 반려는 판정 기능과 함께 더한다.
    status          varchar(20)  not null,
    -- studio가 요청을 저장한 시각.
    requested_at    timestamptz  not null,
    -- review가 받아 저장한 시각.
    received_at     timestamptz  not null,
    constraint ck_review_status check (status in ('REQUESTED'))
);

-- 심사자가 대기 중인 심사를 오래된 것부터 본다.
create index ix_review_status_requested on review (status, requested_at);
