-- 상품 목록은 최근 출시 순으로 읽는다.
create index ix_product_released on product (released_at desc, product_code);
