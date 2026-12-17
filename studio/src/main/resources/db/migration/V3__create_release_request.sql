-- 출시 요청. 승인된 심사 요청 하나를 catalog에 넘긴 기록이다. catalog가 저장했다고 응답한 것만 남는다.
create table release_request (
    -- 앱이 만든 값("rel_" + 16진수 32자). catalog도 이 값을 출시의 id로 쓴다.
    id                varchar(36) primary key,
    project_id        varchar(36) not null,
    -- 출시한 스냅샷의 출처인 심사 요청. 승인된(APPROVED) 요청이다.
    review_request_id varchar(36) not null,
    content_version   bigint      not null,
    status            varchar(20) not null,
    created_at        timestamptz not null,
    -- catalog가 출시를 저장한 시각.
    released_at       timestamptz not null,
    constraint fk_release_request_project foreign key (project_id) references project (id),
    constraint fk_release_request_review_request foreign key (review_request_id) references review_request (id),
    -- 프로젝트의 버전 하나는 한 번만 출시한다. 동시 요청의 최종 방어선. 프로젝트별 최근 순 조회는 이 인덱스로 부족해 아래에 따로 둔다.
    constraint uq_release_request_version unique (project_id, content_version),
    constraint ck_release_request_status check (status in ('COMPLETED'))
);

create index ix_release_request_project on release_request (project_id, created_at desc);

-- 버전별 승인 여부 조회(출시 요청).
create index ix_review_request_version on review_request (project_id, content_version, status);
