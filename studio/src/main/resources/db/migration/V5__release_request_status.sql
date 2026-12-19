-- 출시 요청을 outbox로 catalog에 전달한다. 요청을 먼저 저장하고(REQUESTED), 전달 결과에 따라 COMPLETED나 FAILED로 바꾼다.
alter table release_request drop constraint ck_release_request_status;
alter table release_request add constraint ck_release_request_status check (status in ('REQUESTED', 'COMPLETED', 'FAILED'));

-- catalog가 출시를 저장한 시각. COMPLETED가 되기 전에는 없다.
alter table release_request alter column released_at drop not null;
alter table release_request add constraint ck_release_request_released check ((status = 'COMPLETED') = (released_at is not null));

-- 프로젝트의 버전 하나에 끝나지 않았거나 성공한 출시 요청은 하나다. FAILED는 여럿일 수 있다.
-- catalog가 거절한 버전을 같은 버전으로 다시 출시할 수 있게 한다(새 출시 요청, 새 id).
alter table release_request drop constraint uq_release_request_version;
create unique index uq_release_request_version_active on release_request (project_id, content_version) where status <> 'FAILED';
