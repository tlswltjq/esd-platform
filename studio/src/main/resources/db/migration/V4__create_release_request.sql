-- 출시 요청. 승인된 심사 요청 하나를 catalog에 넘긴 기록이다.
-- 요청을 먼저 저장하고(REQUESTED), catalog의 결과에 따라 COMPLETED나 FAILED로 바꾼다.
create table release_request (
    -- 앱이 만든 값("rel_" + 16진수 32자). catalog도 이 값을 출시의 id로 쓴다.
    id                varchar(36) not null,
    project_id        varchar(36) not null,
    -- 출시한 스냅샷의 출처인 심사 요청. 승인된(APPROVED) 요청이다.
    review_request_id varchar(36) not null,
    content_version   bigint      not null,
    status            varchar(20) not null,
    created_at        datetime(6) not null,
    -- catalog가 출시를 저장한 시각. COMPLETED가 되기 전에는 없다.
    released_at       datetime(6),
    -- FAILED가 아니면 1, FAILED면 null. 아래 유일 제약에 쓴다. 앱은 이 column을 읽거나 쓰지 않는다.
    active            tinyint generated always as (if(status <> 'FAILED', 1, null)) virtual,
    constraint pk_release_request primary key (id),
    constraint fk_release_request_project foreign key (project_id) references project (id),
    constraint fk_release_request_review_request foreign key (review_request_id) references review_request (id),
    constraint ck_release_request_status check (status in ('REQUESTED', 'COMPLETED', 'FAILED')),
    constraint ck_release_request_released check ((status = 'COMPLETED') = (released_at is not null)),
    -- 프로젝트의 버전 하나에 끝나지 않았거나 성공한 출시 요청은 하나다. 동시 요청의 최종 방어선.
    -- FAILED는 여럿일 수 있다. catalog가 거절한 버전을 같은 버전으로 다시 출시할 수 있게 한다(새 출시 요청, 새 id).
    -- MySQL에는 조건이 붙은 유일 제약이 없어 active를 넣어 건다. null은 서로 겹치지 않는다.
    constraint uq_release_request_version_active unique (project_id, content_version, active),
    index ix_release_request_project (project_id, created_at desc)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
