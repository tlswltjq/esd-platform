-- 출시 요청을 outbox로 catalog에 전달한다. 요청을 먼저 저장하고(REQUESTED), 전달 결과에 따라 COMPLETED나 FAILED로 바꾼다.
alter table release_request drop constraint ck_release_request_status;
alter table release_request add constraint ck_release_request_status check (status in ('REQUESTED', 'COMPLETED', 'FAILED'));

-- catalog가 출시를 저장한 시각. COMPLETED가 되기 전에는 없다.
alter table release_request alter column released_at drop not null;
alter table release_request add constraint ck_release_request_released check ((status = 'COMPLETED') = (released_at is not null));
