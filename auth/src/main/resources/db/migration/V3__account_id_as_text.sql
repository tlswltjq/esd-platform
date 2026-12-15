-- 계정 id를 순번에서 무작위 문자열("usr_" + 16진수 32자)로 바꾼다.
-- 다른 서비스가 이 값을 저장하기 시작하면 바꾸기 어렵다. 그 전에 바꾼다.
-- 이미 있는 계정에는 새 id를 만들어 주고, 발급된 토큰은 새 id를 따라가게 옮긴다.
alter table account add column new_id varchar(36);
update account set new_id = 'usr_' || replace(gen_random_uuid()::text, '-', '');

alter table access_token add column new_account_id varchar(36);
update access_token t set new_account_id = a.new_id from account a where a.id = t.account_id;

alter table access_token drop constraint fk_access_token_account;
alter table access_token drop column account_id;
alter table access_token rename column new_account_id to account_id;
alter table access_token alter column account_id set not null;

-- 옛 id 열을 지우면 기본 키와 번호 매기기도 함께 사라진다.
alter table account drop column id;
alter table account rename column new_id to id;
alter table account add constraint pk_account primary key (id);

alter table access_token
    add constraint fk_access_token_account foreign key (account_id) references account (id);
