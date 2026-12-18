-- 결제가 붙으면서 상태가 늘어난다.
--   PENDING -> PAYMENT_PROCESSING -> PAID | FAILED, PAYMENT_PROCESSING -> PENDING(결제 취소), PENDING -> EXPIRED
alter table orders drop constraint ck_orders_status;
alter table orders add constraint ck_orders_status
    check (status in ('PENDING', 'PAYMENT_PROCESSING', 'PAID', 'FAILED', 'EXPIRED'));

-- 이 주문을 결제 중이거나 결제를 끝낸 payment의 결제 id("pay_" + 16진수 32자). 다른 서비스의 값이라 외래 키가 없다.
-- 결제가 취소돼 PENDING으로 돌아가면 다시 비운다.
alter table orders add column payment_id varchar(36);
alter table orders add constraint ck_orders_payment
    check (status in ('PENDING', 'EXPIRED') or payment_id is not null);
