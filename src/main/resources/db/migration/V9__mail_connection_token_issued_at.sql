-- Gmail refresh token 발급(연결·재연결) 시각 (#115). Google OAuth 앱이 Testing 상태면 refresh token이 7일 뒤 만료되므로
-- 만료 예정 시각을 이 값으로 계산한다. updated_at은 동기화마다 바뀌어 기준으로 쓸 수 없다.
ALTER TABLE public.mail_connection ADD COLUMN token_issued_at timestamp(6) with time zone;
-- 기존 연결은 마지막 변경 시각으로 근사한다 (다음 재연결부터 정확해진다)
UPDATE public.mail_connection SET token_issued_at = updated_at WHERE token_issued_at IS NULL;
