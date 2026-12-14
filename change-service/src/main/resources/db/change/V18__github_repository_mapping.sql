-- GitHub App User-to-Server OAuth 및 프로젝트별 복수 저장소 매핑
-- project_integration_mapping은 (project_id, company_member_id, provider) 단일 매핑(Jira)을 유지하고,
-- GitHub의 1:N 복수 저장소 매핑은 전용 하위 테이블로 분리한다.

CREATE TABLE IF NOT EXISTS project_github_repository_mapping (
    repo_mapping_id   UUID         PRIMARY KEY,
    project_id        UUID         NOT NULL,
    company_member_id UUID         NOT NULL,
    connection_id     UUID         NOT NULL REFERENCES external_oauth_connection (connection_id) ON DELETE CASCADE,
    github_repo_id    BIGINT       NOT NULL,
    owner             VARCHAR(255) NOT NULL,
    repo_name         VARCHAR(255) NOT NULL,
    full_name         VARCHAR(512) NOT NULL,
    repo_url          VARCHAR(500) NOT NULL,
    default_branch    VARCHAR(255),
    is_private        BOOLEAN      NOT NULL DEFAULT FALSE,
    enabled           BOOLEAN      NOT NULL DEFAULT TRUE,
    last_verified_at  TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_project_github_repo_mapping_project_member_repo
        UNIQUE (project_id, company_member_id, github_repo_id)
);

CREATE INDEX IF NOT EXISTS idx_project_github_repo_mapping_project_member
    ON project_github_repository_mapping (project_id, company_member_id, enabled);

CREATE INDEX IF NOT EXISTS idx_project_github_repo_mapping_connection
    ON project_github_repository_mapping (connection_id);
