-- 회사별 프로젝트 역할 노출 권한 (예: 원가 보기). 행이 없으면 코드 기본값을 쓴다
CREATE TABLE company_role_permission (
 company_role_permission_id uuid PRIMARY KEY,
 company_id uuid NOT NULL REFERENCES company(company_id),
 permission varchar(50) NOT NULL,
 project_role varchar(30) NOT NULL,
 allowed boolean NOT NULL,
 updated_by uuid REFERENCES company_member(company_member_id),
 updated_at timestamptz NOT NULL,
 CONSTRAINT uk_company_role_permission UNIQUE (company_id, permission, project_role)
);
