-- 창작자가 만드는 프로젝트(게임). 스토어 페이지의 내용을 함께 가진다.
create table project (
    -- 앱이 만든 값("prj_" + 16진수 32자). DB가 번호를 매기지 않는다.
    id                varchar(36)   not null,
    -- 사람이 읽는 코드. 전체에서 유일하다.
    product_code      varchar(50)   not null,
    -- 소유자의 계정 id(auth가 만든 "usr_..."). 다른 서비스의 DB라 외래 키를 걸지 않는다.
    owner_id          varchar(36)   not null,
    title             varchar(200)  not null,
    short_description varchar(500)  not null,
    thumbnail_url     varchar(1000),
    video_url         varchar(1000),
    -- 본문이 100,000자까지라 text(64KB)에 들어가지 않는다.
    content           mediumtext    not null,
    -- 원(KRW) 단위의 정수.
    price             bigint        not null,
    -- 장르 코드를 쉼표로 이은 값(최대 3개, 코드 순). 예: "ACTION,RPG". 없으면 빈 문자열.
    genres            varchar(100)  not null,
    -- 가장 최근에 등록한 빌드. 아직 없으면 null. build가 project를 가리키므로 여기에는 외래 키를 걸지 않는다.
    current_build_id  varchar(36),
    -- 내용(스토어 페이지, 빌드)이 바뀔 때마다 1씩 오른다. 수정과 심사 요청은 자기가 본 값을 함께 보낸다.
    content_version   bigint        not null,
    created_at        datetime(6)   not null,
    updated_at        datetime(6)   not null,
    constraint pk_project primary key (id),
    -- 동시에 같은 코드로 만드는 경우의 최종 방어선.
    constraint uq_project_product_code unique (product_code),
    constraint ck_project_price check (price >= 0),
    -- 내 프로젝트 목록(최근에 만든 순).
    index ix_project_owner (owner_id, created_at desc, id desc)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
