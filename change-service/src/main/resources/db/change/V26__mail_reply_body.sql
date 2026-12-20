-- 고객 회신 메일 발송 본문 (#163). 완료된 요청에 고객이 다시 회신하면 새 요청 분석 맥락으로 쓴다. 기존 발송분은 NULL
ALTER TABLE change_request_mail_reply ADD COLUMN body TEXT;
