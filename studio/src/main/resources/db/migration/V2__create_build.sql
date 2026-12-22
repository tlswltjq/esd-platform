-- 빌드의 기록. 파일 자체는 아직 받지 않는다(이슈 #308). 버전, 파일 이름, 크기, 체크섬만 적는다.
create table build (
    id         varchar(36)  not null,
    project_id varchar(36)  not null,
    version    varchar(100) not null,
    file_name  varchar(255) not null,
    file_size  bigint       not null,
    -- SHA-256의 16진수 64자.
    checksum   varchar(64)  not null,
    created_at datetime(6)  not null,
    constraint pk_build primary key (id),
    constraint fk_build_project foreign key (project_id) references project (id),
    constraint uq_build_project_version unique (project_id, version),
    constraint ck_build_file_size check (file_size > 0)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
