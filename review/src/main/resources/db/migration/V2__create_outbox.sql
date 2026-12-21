-- Kafka에 발행할 것. 업무 변경과 같은 transaction에 넣고, relay가 뒤에서 발행한다. column은 libs/outbox가 정한다.
create table outbox (
    -- 앱이 만든 값("obx_" + 16진수 32자).
    id              varchar(36)  not null,
    -- 넣은 순서. 같은 key의 행은 이 순서대로 전달한다.
    seq             bigint       not null auto_increment,
    -- 무엇을 전달하는가. REVIEW_RESULT(판정 결과), REVIEW_REQUEST_REJECTED(받을 수 없는 심사 요청)다.
    type            varchar(50)  not null,
    -- 순서를 지킬 단위. 둘 다 심사 요청 id다. key는 MySQL의 예약어라 message_key로 쓴다.
    message_key     varchar(64)  not null,
    -- 전달할 본문(JSON).
    payload         mediumtext   not null,
    created_at      datetime(6)  not null,
    -- 전달을 시도한 횟수와 다음에 시도할 시각. 실패할 때마다 간격을 늘린다.
    attempts        integer      not null,
    next_attempt_at datetime(6)  not null,
    -- 전달에 성공한 시각.
    published_at    datetime(6),
    constraint pk_outbox primary key (id),
    constraint uq_outbox_seq unique (seq),
    -- relay가 발행할 행을 찾는다. MySQL에는 조건이 붙은 index가 없어 published_at을 앞에 둔다(발행 전이면 null).
    index ix_outbox_pending (published_at, next_attempt_at),
    -- 같은 key의 발행 전인 행을 넣은 순서로 찾는다.
    index ix_outbox_pending_key (message_key, published_at, seq)
) engine = InnoDB default charset = utf8mb4 collate = utf8mb4_0900_bin;
