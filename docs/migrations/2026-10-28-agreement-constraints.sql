-- 현재 프로젝트에는 Flyway/Liquibase가 없으므로 운영 DB에는 검토 후 수동 적용한다.
-- 중복 데이터가 없는지 확인한 뒤 트랜잭션에서 실행할 것.
BEGIN;
ALTER TABLE proposal_version
    ADD CONSTRAINT uk_proposal_review_version_no UNIQUE (review_version_id, proposal_version_no);
ALTER TABLE change_agreement
    ADD CONSTRAINT uk_change_agreement_response UNIQUE (customer_response_id);
ALTER TABLE agreement_item
    ADD CONSTRAINT uk_agreement_item_request UNIQUE (change_agreement_id, request_item_id);
COMMIT;
