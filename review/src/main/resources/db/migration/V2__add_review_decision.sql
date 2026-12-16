-- 심사자의 판정. 판정 전에는 셋 다 비어 있다.
alter table review
    -- 판정한 심사자의 계정 id(auth의 것). auth의 테이블을 가리키는 외래 키는 없다.
    add column decided_by       varchar(36),
    add column decided_at       timestamptz,
    -- 반려한 까닭. 승인에는 없다.
    add column rejection_reason varchar(2000);

alter table review drop constraint ck_review_status;
alter table review add constraint ck_review_status check (status in ('REQUESTED', 'APPROVED', 'REJECTED'));

-- 판정 전이면 판정 값이 없고, 판정했으면 누가 언제 했는지가 있다. 반려에만 사유가 있다.
alter table review add constraint ck_review_decision check (
    (status = 'REQUESTED' and decided_by is null and decided_at is null and rejection_reason is null)
    or (status = 'APPROVED' and decided_by is not null and decided_at is not null and rejection_reason is null)
    or (status = 'REJECTED' and decided_by is not null and decided_at is not null and rejection_reason is not null)
);
