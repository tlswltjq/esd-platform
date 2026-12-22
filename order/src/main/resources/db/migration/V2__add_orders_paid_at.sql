-- 주문이 PAID가 된 시각. order가 결제 결과를 적용한 시각이다. "결제됐다"는 사실(order.order-paid)에 싣는다.
alter table orders add column paid_at datetime(6);

-- 이 column이 생기기 전에 PAID가 된 주문은 그 시각을 알 수 없다. 주문을 만든 시각으로 채운다.
update orders set paid_at = created_at where status = 'PAID';

-- PAID인 주문에는 그 시각이 있다.
alter table orders add constraint ck_orders_paid_at check (status <> 'PAID' or paid_at is not null);
