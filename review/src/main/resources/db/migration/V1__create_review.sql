-- 심사. studio의 심사 요청 하나에 행 하나다.
-- 문자열은 byte 그대로 비교한다(utf8mb4_0900_bin). 시각은 모두 UTC다.
create table review (
    -- studio가 만든 심사 요청 id를 그대로 쓴다.
    id               varchar(36)   not null,
    -- 아래 넷은 목록에서 보이고 찾을 값이라 스냅샷에서 꺼내 따로 둔다. studio의 테이블을 가리키는 외래 키는 없다.
    project_id       varchar(36)   not null,
    product_code     varchar(50)   not null,
    owner_id         varchar(36)   not null,
    content_version  bigint        not null,
    title            varchar(200)  not null,
    -- 요청 시점의 프로젝트 내용(JSON). 본문이 길어 MySQL의 text(64KB)에 들어가지 않는다.
    snapshot         mediumtext    not null,
    status           varchar(20)   not null,
    -- studio가 요청을 저장한 시각.
    requested_at     datetime(6)   not null,
    -- review가 받아 저장한 시각.
    received_at      datetime(6)   not null,
    -- 심사자의 판정. 판정 전에는 셋 다 비어 있다.
    -- 판정한 심사자의 계정 id(auth의 것). auth의 테이블을 가리키는 외래 키는 없다.
    decided_by       varchar(36),
    decided_at       datetime(6),
    -- 반려한 까닭. 승인에는 없다.
    rejection_reason varchar(2000),
    constraint pk_review primary key (id),
    constraint ck_review_status check (status in ('REQUESTED', 'APPROVED', 'REJECTED')),
    -- 판정 전이면 판정 값이 없고, 판정했으면 누가 언제 했는지가 있다. 반려에만 사유가 있다.
    constraint ck_review_decision check (
        (status = 'REQUESTED' and decided_by is null and decided_at is null and rejection_reason is null)
        or (status = 'APPROVED' and decided_by is not null and decided_at is not null and rejection_reason is null)
        or (status = 'REJECTED' and decided_by is not null and decided_at is not null and rejection_reason is not null)
    ),
    -- 심사자가 대기 중인 심사를 오래된 것부터 본다.
    index ix_review_status_requested (status, requested_at)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
