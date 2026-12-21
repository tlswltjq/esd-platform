-- 그 계정이 그 주문에 만든 결제를 만든 순서로 찾는다(#493).
-- admission을 요청할 때 가장 최근에 취소된 결제를 찾는다(OrderAdmissionRequester). 취소된 결제는 uq_payment_order_account_active에 없다.
create index ix_payment_order_account on payment (order_id, account_id, created_at);
