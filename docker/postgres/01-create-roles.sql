-- 클러스터 전체에서 한 번 실행한다.
-- 비밀번호는 psql -v 로 전달한다. 이 파일에는 비밀번호를 저장하지 않는다.

SELECT format('CREATE ROLE identity_app LOGIN PASSWORD %L', :'identity_app_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'identity_app') \gexec
ALTER ROLE identity_app LOGIN PASSWORD :'identity_app_password';

SELECT format('CREATE ROLE project_app LOGIN PASSWORD %L', :'project_app_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'project_app') \gexec
ALTER ROLE project_app LOGIN PASSWORD :'project_app_password';

SELECT format('CREATE ROLE change_app LOGIN PASSWORD %L', :'change_app_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'change_app') \gexec
ALTER ROLE change_app LOGIN PASSWORD :'change_app_password';

SELECT format('CREATE ROLE billing_app LOGIN PASSWORD %L', :'billing_app_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'billing_app') \gexec
ALTER ROLE billing_app LOGIN PASSWORD :'billing_app_password';

SELECT format('CREATE ROLE weave_cutover LOGIN PASSWORD %L', :'weave_cutover_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'weave_cutover') \gexec
ALTER ROLE weave_cutover LOGIN PASSWORD :'weave_cutover_password';
