-- 메일 회신 분석이 요청 항목을 바꾼(추가·수정·철회) 시각. 신규 변경 요청 알림에 쓴다
ALTER TABLE request_source ADD COLUMN item_changed_at timestamp(6) with time zone;

-- 이미 분석된 회신: 항목이 나온 회신은 수집 시각으로 채운다 (철회만 한 회신은 기록이 없어 채울 수 없다)
UPDATE request_source rs SET item_changed_at = rs.created_at
 WHERE rs.external_message_id IS NOT NULL
   AND EXISTS (SELECT 1 FROM request_item ri WHERE ri.request_source_id = rs.request_source_id);
