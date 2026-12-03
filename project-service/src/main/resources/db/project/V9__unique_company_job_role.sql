-- Fail migration rather than silently select one of multiple existing company roles.
CREATE UNIQUE INDEX uq_job_role_company_code ON job_role(company_id, job_role_code);
