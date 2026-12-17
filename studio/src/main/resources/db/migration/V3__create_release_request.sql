-- 출시 요청. 승인된 심사 요청 하나를 catalog에 출시한 기록이다.
create table release_request (
    -- 앱이 만든 값("rel_" + 16진수 32자). catalog도 이 값을 출시의 id로 쓴다.
    id                varchar(36) primary key,
    project_id        varchar(36) not null,
    content_version   bigint      not null,
    -- 출시의 근거가 된 승인된 심사 요청.
    review_request_id varchar(36) not null,
    -- 지금은 COMPLETED뿐이다. catalog가 응답한 뒤에만 저장한다.
    status            varchar(20) not null,
    created_at        timestamptz not null,
    -- catalog가 출시를 저장한 시각.
    released_at       timestamptz not null,
    constraint fk_release_request_project foreign key (project_id) references project (id),
    constraint fk_release_request_review_request foreign key (review_request_id) references review_request (id),
    constraint ck_release_request_status check (status in ('COMPLETED')),
    -- 버전 하나에 출시 요청은 하나다. 동시에 들어온 요청의 최종 방어선.
    constraint uq_release_request_version unique (project_id, content_version)
);
