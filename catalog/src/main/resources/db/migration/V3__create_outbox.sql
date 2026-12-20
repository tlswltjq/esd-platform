-- Kafka에 발행할 것. 업무 변경과 같은 transaction에 넣고, relay가 뒤에서 발행한다.
create table outbox (
    -- 앱이 만든 값("obx_" + 16진수 32자).
    id              varchar(36)  primary key,
    -- 넣은 순서. 같은 key의 행은 이 순서대로 전달한다.
    seq             bigint       generated always as identity,
    -- 무엇을 전달하는가. RELEASE_COMPLETED(출시 완료), RELEASE_REJECTED(출시 거절)다.
    type            varchar(50)  not null,
    -- 순서를 지킬 단위. 둘 다 출시 요청 id다.
    key             varchar(64)  not null,
    -- 전달할 본문(JSON).
    payload         text         not null,
    created_at      timestamptz  not null,
    -- 전달을 시도한 횟수와 다음에 시도할 시각. 실패할 때마다 간격을 늘린다.
    attempts        integer      not null,
    next_attempt_at timestamptz  not null,
    -- 전달에 성공한 시각.
    published_at    timestamptz,
    -- 받는 쪽이 4xx로 거절한 시각과 상태 코드. HTTP 전달에서 쓰던 열이다. Kafka 발행에서는 채워지지 않는다. library가 읽어서 둔다.
    failed_at       timestamptz,
    failed_status   integer,
    constraint uq_outbox_seq unique (seq),
    constraint ck_outbox_done check (published_at is null or failed_at is null)
);

-- relay가 전달할 행을 찾는다. 끝난 행(성공, 거절)은 index에 없다.
create index ix_outbox_pending on outbox (next_attempt_at) where published_at is null and failed_at is null;
-- 같은 key의 앞선 행이 남았는지 확인한다.
create index ix_outbox_pending_key on outbox (key, seq) where published_at is null and failed_at is null;

