-- failed_at, failed_status는 HTTP로 전달할 때 받는 쪽의 4xx를 적던 column이다.
-- Kafka 발행에는 받는 쪽의 거절이 없어서 적는 곳이 없다. column과 그것을 쓰던 조건을 없앤다.
-- 거절로 적힌 행이 남아 있었다면 다시 발행 대상이 된다. rebuild는 배포한 적이 없어 그런 행은 없다.
drop index ix_outbox_pending;
drop index ix_outbox_pending_key;
alter table outbox drop constraint ck_outbox_done;
alter table outbox drop column failed_at;
alter table outbox drop column failed_status;

-- relay가 발행할 행을 찾는다. 발행한 행은 index에 없다.
create index ix_outbox_pending on outbox (next_attempt_at) where published_at is null;
-- 같은 key의 앞선 행이 남았는지 확인한다.
create index ix_outbox_pending_key on outbox (key, seq) where published_at is null;
