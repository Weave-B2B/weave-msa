CREATE TABLE project_settlement_plan (
    project_id uuid PRIMARY KEY,
    revision bigint NOT NULL DEFAULT 0,
    context_hash varchar(64) NOT NULL,
    rows jsonb NOT NULL DEFAULT '[]',
    receipts jsonb NOT NULL DEFAULT '[]',
    updated_by uuid NOT NULL,
    updated_at timestamptz NOT NULL
);

-- project와 company_member는 다른 서비스 스키마의 소유 데이터라 FK를 만들지 않는다(#18, #22).
