-- 변경 요청 읽음 (회사 구성원별). 한 번 연 요청은 신규 알림에서 뺀다.
CREATE TABLE change_request_view (
    change_request_view_id uuid PRIMARY KEY,
    change_request_id uuid NOT NULL REFERENCES change_request (change_request_id),
    company_member_id uuid NOT NULL,
    viewed_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT uk_change_request_view_member UNIQUE (company_member_id, change_request_id)
);

