-- 목록의 정렬(최근 출시 순, 가격 순). 마지막 키는 상품 코드다.
create index ix_store_product_first_released on store_product (first_released_at desc, product_code);
create index ix_store_product_price on store_product (price, product_code);
