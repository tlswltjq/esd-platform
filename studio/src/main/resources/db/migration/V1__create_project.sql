-- 창작자가 만드는 프로젝트(게임). 스토어 페이지의 내용을 함께 가진다.
create table project (
    -- 앱이 만든 값("prj_" + 16진수 32자). DB가 번호를 매기지 않는다.
    id                varchar(36)   primary key,
    -- 사람이 읽는 코드. 전체에서 유일하다.
    product_code      varchar(50)   not null,
    -- 소유자의 계정 id(auth가 만든 "usr_..."). 다른 서비스의 DB라 외래 키를 걸지 않는다.
    owner_id          varchar(36)   not null,
    title             varchar(200)  not null,
    short_description varchar(500)  not null,
    thumbnail_url     varchar(1000),
    video_url         varchar(1000),
    content           text          not null,
    -- 원(KRW) 단위의 정수.
    price             bigint        not null,
    -- 장르 코드를 쉼표로 이은 값(최대 3개, 코드 순). 예: "ACTION,RPG". 없으면 빈 문자열.
    genres            varchar(100)  not null,
    -- 가장 최근에 등록한 빌드. 아직 없으면 null. build가 project를 가리키므로 여기에는 외래 키를 걸지 않는다.
    current_build_id  varchar(36),
    -- 내용(스토어 페이지, 빌드)이 바뀔 때마다 1씩 오른다. 수정과 심사 요청은 자기가 본 값을 함께 보낸다.
    content_version   bigint        not null,
    created_at        timestamptz   not null,
    updated_at        timestamptz   not null,
    -- 동시에 같은 코드로 만드는 경우의 최종 방어선.
    constraint uq_project_product_code unique (product_code),
    constraint ck_project_price check (price >= 0)
);

-- 내 프로젝트 목록(최근에 만든 순).
create index ix_project_owner on project (owner_id, created_at desc, id desc);

-- 빌드의 기록. 파일 자체는 아직 받지 않는다(이슈 #308). 버전, 파일 이름, 크기, 체크섬만 적는다.
create table build (
    id         varchar(36)  primary key,
    project_id varchar(36)  not null,
    version    varchar(100) not null,
    file_name  varchar(255) not null,
    file_size  bigint       not null,
    -- SHA-256의 16진수 64자.
    checksum   varchar(64)  not null,
    created_at timestamptz  not null,
    constraint fk_build_project foreign key (project_id) references project (id),
    constraint uq_build_project_version unique (project_id, version),
    constraint ck_build_file_size check (file_size > 0)
);

-- 심사 요청. 요청한 시점의 내용을 snapshot에 굳혀 둔다. 그 뒤에 프로젝트를 고쳐도 심사 대상은 바뀌지 않는다.
create table review_request (
    id              varchar(36) primary key,
    project_id      varchar(36) not null,
    content_version bigint      not null,
    build_id        varchar(36) not null,
    -- 요청 시점의 프로젝트 내용(JSON).
    snapshot        text        not null,
    -- 지금은 REQUESTED뿐이다. 결과(승인, 반려)는 review 단계에서 더한다.
    status          varchar(20) not null,
    created_at      timestamptz not null,
    constraint fk_review_request_project foreign key (project_id) references project (id),
    constraint fk_review_request_build foreign key (build_id) references build (id),
    constraint ck_review_request_status check (status in ('REQUESTED'))
);

-- 프로젝트 하나에 진행 중인 심사 요청은 하나뿐이다. 동시에 들어온 요청의 최종 방어선.
create unique index uq_review_request_active on review_request (project_id) where status = 'REQUESTED';
create index ix_review_request_project on review_request (project_id, created_at desc);
