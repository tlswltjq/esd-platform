-- 만료 처리(만료 시각이 지난 PENDING 주문 찾기)가 쓰는 인덱스. PENDING인 행만 담는다.
create index ix_orders_pending_expires on orders (expires_at) where status = 'PENDING';
