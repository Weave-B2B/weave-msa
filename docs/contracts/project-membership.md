# 프로젝트 생성과 멤버 배정

- 활성 회사 구성원(OWNER/ADMIN/COMPANY_ADMIN/PM/APPROVER/MEMBER)은 프로젝트를 생성할 수 있다.
- 생성자는 프로젝트 PM으로 등록한다. 별도 담당 PM을 선택한 경우에도 생성자의 PM 배정은 유지한다.
- 회사 가입·회사 이메일 인증은 기존 프로젝트의 접근 권한을 자동으로 부여하지 않는다.
- 프로젝트 내용 조회는 현재 배정된 프로젝트 멤버만 가능하다. 기존의 PM 전용 변경·VIEWER 변경 차단은 유지한다.
- 기존 프로젝트 멤버 추가는 회사 소유자·관리자 또는 해당 프로젝트 PM이 수행한다.
- 대상자는 같은 회사의 활성 구성원이어야 한다. 초대 대기·비활성·다른 회사 구성원은 추가할 수 없다.

## 기존 API 연결

| 기능 | API | 본문/반환 |
| --- | --- | --- |
| 프로젝트 생성 | POST /api/v1/projects | 기존 ProjectCreateRequest / 201 ProjectCreateResponse |
| 회사 구성원 조회 | GET /api/v1/companies/{companyId}/members | CompanyMemberResponse 배열 (추가 후보는 ACTIVE만 표시) |
| 프로젝트 멤버 조회 | GET /api/v1/projects/{projectId}/members | ProjectMemberResponse 배열 |
| 프로젝트 멤버 추가 | POST /api/v1/projects/{projectId}/members | companyMemberId, projectRole / 201 ProjectMemberResponse |

프론트는 멤버 탭에서 조회·추가를 제공하며 PM(프로젝트 관리자), MEMBER(구성원), VIEWER(읽기 전용)를 선택한다. 기존 멤버의 역할 변경·제거 UI는 이번 변경에 포함하지 않는다.

기존 오류 계약: 관리 권한 없음 403 COMMON_PROJECT_MEMBER_MANAGEMENT_FORBIDDEN, 다른 회사 대상 400 COMMON_PROJECT_MEMBER_COMPANY_MISMATCH, 비활성 대상 409 COMMON_PROJECT_MEMBER_TARGET_NOT_ACTIVE, 중복 배정 409 COMMON_PROJECT_MEMBER_ALREADY_EXISTS.

## 워크스페이스 선택

동일 이름의 회사라도 companyId가 다르면 별도 워크스페이스다. 로그인한 사용자의 활성 소속만 선택할 수 있고, 선택 ID를 계정별 브라우저 설정으로 기억한다. 프론트는 X-Company-Id를 선택 회사에 맞추고 이전 회사의 진행 중 응답을 무시한다. 서버는 실제 활성 회사 소속과 프로젝트 배정을 별도로 검증한다.

DB 마이그레이션·운영 데이터 권한 일괄 변경은 없다. 기존 프로젝트는 멤버 배정을 직접 완료해야 한다.
