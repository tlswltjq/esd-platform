-- 심사 요청. 요청한 시점의 내용을 snapshot에 굳혀 둔다. 그 뒤에 프로젝트를 고쳐도 심사 대상은 바뀌지 않는다.
create table review_request (
    id               varchar(36)   not null,
    project_id       varchar(36)   not null,
    content_version  bigint        not null,
    build_id         varchar(36)   not null,
    -- 요청 시점의 프로젝트 내용(JSON). 본문이 100,000자까지라 text(64KB)에 들어가지 않는다.
    snapshot         mediumtext    not null,
    -- REQUESTED(심사 중), APPROVED(승인), REJECTED(반려), FAILED(review가 받지 않음. 다시 요청할 수 있다).
    status           varchar(20)   not null,
    created_at       datetime(6)   not null,
    -- 심사자가 판정한 시각. review가 알려 준 값이다.
    decided_at       datetime(6),
    -- 반려한 까닭. 승인에는 없다.
    rejection_reason varchar(2000),
    -- 진행 중(REQUESTED)이면 1, 아니면 null. 아래 유일 제약에 쓴다. 앱은 이 column을 읽거나 쓰지 않는다.
    active           tinyint generated always as (if(status = 'REQUESTED', 1, null)) virtual,
    constraint pk_review_request primary key (id),
    constraint fk_review_request_project foreign key (project_id) references project (id),
    constraint fk_review_request_build foreign key (build_id) references build (id),
    constraint ck_review_request_status check (status in ('REQUESTED', 'APPROVED', 'REJECTED', 'FAILED')),
    -- 결과 전이면 결과 값이 없고, 결과가 있으면 시각이 있다. 반려에만 사유가 있다. FAILED에는 심사 결과가 없다.
    constraint ck_review_request_result check (
        (status in ('REQUESTED', 'FAILED') and decided_at is null and rejection_reason is null)
        or (status = 'APPROVED' and decided_at is not null and rejection_reason is null)
        or (status = 'REJECTED' and decided_at is not null and rejection_reason is not null)
    ),
    -- 프로젝트 하나에 진행 중인 심사 요청은 하나뿐이다. 동시에 들어온 요청의 최종 방어선.
    -- MySQL에는 조건이 붙은 유일 제약이 없어 active를 넣어 건다. null은 서로 겹치지 않아 끝난 요청은 여럿일 수 있다.
    constraint uq_review_request_active unique (project_id, active),
    index ix_review_request_project (project_id, created_at desc),
    -- 버전별 승인 여부 조회(출시 요청).
    index ix_review_request_version (project_id, content_version, status)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
