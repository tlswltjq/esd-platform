-- review가 알린 심사 결과. 결과가 나오기 전에는 둘 다 비어 있다.
alter table review_request
    -- 심사자가 판정한 시각. review가 알려 준 값이다.
    add column decided_at       timestamptz,
    -- 반려한 까닭. 승인에는 없다.
    add column rejection_reason varchar(2000);

alter table review_request drop constraint ck_review_request_status;
alter table review_request add constraint ck_review_request_status check (status in ('REQUESTED', 'APPROVED', 'REJECTED'));

-- 결과 전이면 결과 값이 없고, 결과가 있으면 시각이 있다. 반려에만 사유가 있다.
alter table review_request add constraint ck_review_request_result check (
    (status = 'REQUESTED' and decided_at is null and rejection_reason is null)
    or (status = 'APPROVED' and decided_at is not null and rejection_reason is null)
    or (status = 'REJECTED' and decided_at is not null and rejection_reason is not null)
);
