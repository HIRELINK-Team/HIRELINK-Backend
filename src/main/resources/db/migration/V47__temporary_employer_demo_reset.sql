-- 기존 시연 계정은 전용 Google 로그인으로 토큰을 받아야 초기화할 수 있다.
ALTER TABLE temporary_employer_business_demo ADD COLUMN refresh_token TEXT;
