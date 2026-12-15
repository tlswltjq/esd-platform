-- 계정 타입에 심사자(REVIEWER)를 더한다. 가입 API로는 고를 수 없다. 그 규칙은 앱이 지킨다(SignupInputValidator).
alter table account drop constraint ck_account_type;
alter table account add constraint ck_account_type check (type in ('MEMBER', 'CREATOR', 'REVIEWER'));
