-- 취소되지 않은 결제를 주문마다 하나에서 "주문과 계정마다 하나"로 바꾼다(#463).
-- 주문마다 하나였을 때는, 다른 계정이 남의 주문 id로 만든 결제 행이 남으면 실제 구매자의 결제가 막혔다.
-- 결제 행은 구매자를 확인하기(order의 admission) 전에 만들어지기 때문이다.
-- 주문이 두 번 결제되지는 않는다. order가 주문 하나에 결제 id 하나만 받아들인다.
drop index uq_payment_order_active;
create unique index uq_payment_order_account_active on payment (order_id, account_id) where status <> 'CANCELED';

-- 오래된 PROCESSING 결제를 만든 순서로 찾는다(StalePaymentScheduler).
create index ix_payment_processing on payment (created_at) where status = 'PROCESSING';
