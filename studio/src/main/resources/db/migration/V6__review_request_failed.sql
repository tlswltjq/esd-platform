-- review가 심사 요청을 4xx로 거절하면 다시 전달하지 않는다. 그 요청을 FAILED로 끝내 창작자가 다시 요청할 수 있게 한다.
alter table review_request drop constraint ck_review_request_status;
alter table review_request add constraint ck_review_request_status check (status in ('REQUESTED', 'APPROVED', 'REJECTED', 'FAILED'));

-- FAILED에는 심사 결과가 없다.
alter table review_request drop constraint ck_review_request_result;
alter table review_request add constraint ck_review_request_result check (
    (status in ('REQUESTED', 'FAILED') and decided_at is null and rejection_reason is null)
    or (status = 'APPROVED' and decided_at is not null and rejection_reason is null)
    or (status = 'REJECTED' and decided_at is not null and rejection_reason is not null)
);
