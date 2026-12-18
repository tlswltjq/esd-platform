-- 테이블 이름을 다른 서비스와 같은 규칙으로 맞춘다. store의 DB는 store만 쓰므로 store_ 접두어가 필요 없다.
alter table store_product rename to product;
alter index store_product_pkey rename to product_pkey;

-- 목록의 정렬(최근 출시 순, 가격 순). 마지막 키는 상품 코드다.
create index ix_product_first_released on product (first_released_at desc, product_code);
create index ix_product_price on product (price, product_code);
