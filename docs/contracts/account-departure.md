# 회사 나가기·회원 탈퇴

로그인한 사용자만 자신의 계정과 소속 회사에 대해 호출한다. 회사 이메일 인증이나 요청 본문의 역할로 권한을 대신하지 않는다. 재인증은 비밀번호가 있는 계정(이메일+Google 연결 포함)은 현재 비밀번호, Google 전용 계정은 동일 Google sub의 유효한 ID token으로 한다. 둘을 동시에 보내지 않는다.

| Method | 경로 | 요청 | 성공 |
| --- | --- | --- | --- |
| GET | /api/v1/users/me/departure-options | 없음 | 200, 아래 DTO |
| POST | /api/v1/companies/{companyId}/leave | currentPassword 또는 idToken, confirmation=LEAVE_COMPANY | 204 |
| POST | /api/v1/companies/{companyId}/ownership-transfer | targetCompanyMemberId, proof={currentPassword 또는 idToken, confirmation=TRANSFER_OWNERSHIP} | 204 |
| POST | /api/v1/users/me/withdraw | currentPassword 또는 idToken, confirmation=WITHDRAW_ACCOUNT | 204 + refresh cookie 만료 |

GET 반환: passwordRequired, googleReauthenticationAvailable, canWithdraw, memberships[]. 회사별 companyId/companyName/companyMemberId/memberRole/lastOwner/canLeave 및 transferTargets[{companyMemberId,memberName}]. LEFT 이력은 선택 대상에서 제외한다. 옵션은 화면 안내이며 POST 시 다시 검사한다.

- 회사 나가기: 해당 회사의 멤버십 LEFT, 활성 프로젝트 멤버십 removed_at 설정. 다른 회사·계정·세션 유지. 재참여는 새 초대와 새 구성원 ID를 사용한다.
- 소유권 이전: ACTIVE OWNER만 같은 회사의 다른 ACTIVE 연결 사용자에게 이전. 대상 OWNER, 본인 ADMIN. 마지막 소유자는 이전 후 나가거나 탈퇴할 수 있다. 회사 자체는 삭제하지 않는다.
- 회원 탈퇴: 모든 멤버십을 LEFT로 처리하고 표시 이름/이메일을 익명화한다. 사용자 행은 withdrawn:{userId}로 남기고 이메일·비밀번호를 비운다. 모든 세션을 폐기하고 비밀번호 재설정·이메일 가입 인증 토큰 및 회사 이메일 인증 기록을 무효화한다.
- 업무·감사 데이터와 작성자 FK는 보존한다. 과거 업무 본문·감사 기록의 모든 개인정보를 일괄 삭제하는 기능은 아니다. 회사 감사 테이블은 company_id가 필수여서 회사별로 탈퇴를 기록하며, 무소속 사용자는 탈퇴된 사용자 행으로 남는다.
- 같은 이메일/Google로 재가입은 새 사용자 ID. 이전 회사·프로젝트 권한은 자동 복구하지 않는다. 기존 LEFT 이력을 ACTIVE로 바꾸는 관리 API도 차단한다.
- 사용자 행과 회사 행을 일정한 순서로 잠가 동시 나가기·탈퇴·소유권 이전에도 마지막 활성 OWNER를 보호한다. 로그인·비밀번호 재설정·초대 수락도 탈퇴와 충돌하지 않도록 잠금을 사용한다.
- Gmail 작업은 기존 identity 구성원 조회로 활성 여부를 확인한 뒤에만 Google을 호출한다. 나간 구성원은 다음 작업에서 연결을 REVOKED로 바꾸고 로컬 refresh token을 비운다. 이미 진행 중이던 외부 호출의 취소나 Google 측 OAuth 승인 자체의 삭제를 보장하지는 않는다. identity 장애 때는 외부 수집을 진행하지 않는다.

주요 오류: 인증 누락/폐기 세션 401 GLOBAL_UNAUTHORIZED, 잘못된 입력 400 GLOBAL_INVALID_INPUT, 현재 비밀번호 오류 400 COMMON_PASSWORD_CURRENT_INVALID, 마지막 소유자 409 COMMON_COMPANY_LAST_OWNER, 다른 Google 사용자 403 COMMON_AUTH_GOOGLE_REAUTH_MISMATCH, 잘못된 이전 대상 400 COMMON_COMPANY_OWNERSHIP_TRANSFER_INVALID, 나간 멤버 재활성화 409 COMMON_COMPANY_MEMBER_LEFT. 타 회사 접근 및 소유자 권한 오류는 기존 회사 접근/역할 오류를 사용한다.

새 SQL 마이그레이션·내부 API·배포 순서 제약은 추가하지 않는다. 기존 사용자/멤버십/세션 컬럼과 기존 내부 API를 사용한다. 프론트는 성공 후 소속 정보를 다시 읽고, 회원 탈퇴 성공 시에만 로컬 로그인 정보를 비운다.

검증: AccountDepartureIntegrationTest는 WEAVE_DB_TEST=true인 독립 PostgreSQL에서 실제 HTTP/JWT/DB로 실행하며 Google 토큰 검증 경계만 대체한다. 실제 Google 팝업은 등록된 origin에서 별도 확인한다.
