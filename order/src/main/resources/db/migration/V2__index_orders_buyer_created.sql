-- 내 주문 목록(구매자별 최근 순)이 쓰는 인덱스. 생성 시각이 같으면 id 역순이다.
create index ix_orders_buyer_created on orders (buyer_id, created_at desc, id desc);
