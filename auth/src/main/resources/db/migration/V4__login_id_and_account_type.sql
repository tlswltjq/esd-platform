-- 로그인을 이메일에서 로그인 아이디로 바꾸고, 계정에 타입을 둔다.
alter table account add column login_id varchar(20);
alter table account add column type varchar(20);

-- 이미 있는 계정은 구매자로 두고, 로그인 아이디는 계정 id의 16진수 앞 20자로 채운다.
-- 그 계정의 사람은 이 아이디를 모른다. 실제 사용자가 생기기 전이라 받아들인다.
update account set login_id = substr(id, 5, 20), type = 'MEMBER';

alter table account alter column login_id set not null;
alter table account alter column type set not null;

-- 로그인 아이디는 전체에서 유일하다. 동시에 같은 아이디로 가입하는 경우의 최종 방어선.
alter table account add constraint uq_account_login_id unique (login_id);
alter table account add constraint ck_account_type check (type in ('MEMBER', 'CREATOR'));

-- 이메일은 전체가 아니라 같은 타입 안에서만 유일하다.
alter table account drop constraint uq_account_email;
alter table account add constraint uq_account_type_email unique (type, email);
