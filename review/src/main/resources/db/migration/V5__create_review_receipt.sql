-- 심사 요청 id마다 처음 내린 결론 하나(#474). 받아서 심사로 저장했거나(ACCEPTED), 받을 수 없어 거절했다(REJECTED).
-- 처리는 이 table에 id를 먼저 넣어 차지한 쪽만 한다. 그래서 같은 id에 심사와 거절이 함께 생기지 않고,
-- 거절한 id로 고친 요청이 다시 와도 심사로 저장하지 않는다. studio는 거절된 요청을 이미 FAILED로 끝냈다.
create table review_receipt (
    -- studio가 만든 심사 요청 id(rvw_). 심사로 저장했으면 review.id와 같다.
    review_request_id varchar(36)  primary key,
    outcome           varchar(20)  not null,
    -- 결론을 내린 시각.
    decided_at        timestamptz  not null,
    constraint ck_review_receipt_outcome check (outcome in ('ACCEPTED', 'REJECTED'))
);

-- 이미 저장된 심사는 받은 것이다. 전에 거절한 id는 기록이 없어 옮기지 못한다.
insert into review_receipt (review_request_id, outcome, decided_at)
select id, 'ACCEPTED', received_at from review;
