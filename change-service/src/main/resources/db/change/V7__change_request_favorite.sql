-- 변경 요청 즐겨찾기 (회사 구성원별). 수신함에서 앞으로 올린다.
CREATE TABLE change_request_favorite (
    change_request_favorite_id uuid PRIMARY KEY,
    change_request_id uuid NOT NULL REFERENCES change_request (change_request_id),
    company_member_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT uk_change_request_favorite_member UNIQUE (company_member_id, change_request_id)
);
