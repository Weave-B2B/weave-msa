#!/usr/bin/env bash
set -Eeuo pipefail

psql_opts=()
if [[ -n "${POSTGRES_USER:-}" ]]; then psql_opts+=(--username "$POSTGRES_USER"); fi
if [[ -n "${POSTGRES_DB:-}" ]]; then psql_opts+=(--dbname "$POSTGRES_DB"); fi

psql "${psql_opts[@]}" -v ON_ERROR_STOP=1 -v identity_app_password="${IDENTITY_APP_PASSWORD:-identity_app}" \
  -v project_app_password="${PROJECT_APP_PASSWORD:-project_app}" \
  -v change_app_password="${CHANGE_APP_PASSWORD:-change_app}" \
  -v billing_app_password="${BILLING_APP_PASSWORD:-billing_app}" \
  -v weave_cutover_password="${WEAVE_CUTOVER_PASSWORD:-weave_cutover}" \
  -f /docker-entrypoint-initdb.d/01-create-roles.sql.in

psql "${psql_opts[@]}" -v ON_ERROR_STOP=1 -f /docker-entrypoint-initdb.d/02-grant-weave.sql.in
