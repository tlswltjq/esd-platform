-- 상품 목록을 최근 출시 순(offset)이 아니라 상품 코드 순(keyset)으로 읽는다(#476).
-- 상품 코드는 primary key라 따로 index가 필요 없다. 쓰지 않게 된 index를 없앤다.
drop index ix_product_released;
