-- outbox의 column key를 message_key로 바꾼다(#503). key는 MySQL의 예약어라 library의 SQL을 두 DB에서 같게 쓸 수 없다.
-- 조건이 붙은 index 둘(ix_outbox_pending_key 등)은 column을 따라간다.
alter table outbox rename column key to message_key;
