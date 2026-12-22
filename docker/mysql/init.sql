-- docker compose의 MySQL이 처음 뜰 때 한 번 실행된다(data volume이 비어 있을 때).
-- 서비스마다 database를 하나씩 둔다. table은 서비스가 기동할 때 Flyway가 만든다.
-- order의 database는 orders다. order는 MySQL의 예약어다.
create database auth;
create database studio;
create database review;
create database catalog;
create database store;
create database orders;
create database payment;
create database license;

-- 로컬 실행용 계정. 위 database에만 권한이 있다.
create user 'esd'@'%' identified by 'esd';
grant all privileges on auth.* to 'esd'@'%';
grant all privileges on studio.* to 'esd'@'%';
grant all privileges on review.* to 'esd'@'%';
grant all privileges on catalog.* to 'esd'@'%';
grant all privileges on store.* to 'esd'@'%';
grant all privileges on orders.* to 'esd'@'%';
grant all privileges on payment.* to 'esd'@'%';
grant all privileges on license.* to 'esd'@'%';
