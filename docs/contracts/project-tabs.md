# 프로젝트 작업·일정 및 예산·정산

## 작업·일정
- `GET /api/v1/integrations/jira/projects/{projectId}/work?query=&cursor=`
- `GET /api/v1/integrations/jira/projects/{projectId}/work/{key}`
- 로그인 사용자의 프로젝트 접근 권한과 Jira 연결·프로젝트 매핑을 확인합니다. Jira는 읽기만 하며 외부 상태를 CR 진행 상태로 바꾸지 않습니다.
- 목록 응답: `scope`, `items: [{ issue, dueDate }]`, `nextCursor`, `fetchedAt`. issue는 기존 JiraIssueDto의 key·title·status·status_category·assignee·issue_type·updated_at·url 등의 형식을 재사용합니다.
- 한 페이지 최대 50건. 다음 조회는 반환된 nextCursor와 같은 검색어를 전달합니다. 커서는 사용자·프로젝트·Jira 사이트·매핑·검색어에 묶이며 15분 후 만료됩니다.
- 미연결 응답은 scope.connected=false와 사유, 빈 items입니다. 실제 통신 실패는 빈 목록으로 바꾸지 않습니다.
- 인증 없음 401, 프로젝트 접근 거절 403, 잘못되거나 만료된 커서 400 INTEGRATION_INVALID_INPUT, 매핑 밖 이슈 403 INTEGRATION_PROJECT_NOT_ALLOWED, 외부 통신 실패 502 INTEGRATION_EXTERNAL_UNAVAILABLE. 기존 인증·연동 오류 계약을 사용합니다.
- 필터는 현재 불러온 업무에 적용됩니다. 검색은 Jira 서버에서 수행합니다.
- 일정은 프로젝트 시작·종료일과 조회된 Jira 마감일만 표시합니다. AI 예상 일정은 자동 반영하지 않습니다.
- Jira 실시간 조회이므로 과거 동기화 이력으로 표시하지 않습니다. CR 연결 저장 기능은 아직 없어 임의로 연결하지 않습니다.

## 프로젝트 예산
- 신규 `GET /api/v1/projects/{projectId}/margin-basis`: 변경 요청 ID 없이 기존 Preview DTO 반환. 기존 프로젝트 접근·ANALYZE 권한을 유지하며 Cache-Control: no-store입니다.
- status: BASIS_REQUIRED(기준 없음), BASIS_STALE(합의·통화 확인 필요), UNSUPPORTED_CONTRACT(원화 도급 이외), ZERO_REVENUE, READY.
- basis에는 revision·asOf·contractRevenue·expectedDirectCost·includedAgreementIds가 포함됩니다. agreements는 확정 합의 목록, beforeRatio는 해당 기준의 마진입니다. afterRatio는 프로젝트 예산 조회에서는 null입니다.
- 기준 없음·오래된 기준의 마진은 null이며 화면도 미확인으로 표시합니다.
- 기준 저장은 기존 `POST /api/v1/projects/{projectId}/margin-basis`를 사용합니다. expectedRevision·기준일·확정 합의 포함 여부 검증과 기존 오류 계약을 유지합니다.
- 고객 합의 확정과 예산 기준 포함은 별개입니다. 합의가 끝났다는 이유만으로 예산 반영됨을 표시하지 않습니다.

## 정산
- 기존 billing의 settlement-plan 조회·저장 및 청구 상세·입금 확인 기능을 재사용합니다. 새 청구 발행 기능은 추가하지 않았습니다.
- 쓰기 버튼은 프로젝트 접근 확인 후 관리 권한이 있는 경우만 표시하며 서버 권한 검사를 유지합니다.
- 실제 집행 원가·투입 시간 집계는 아직 연결되지 않아 숫자를 만들지 않습니다.
- 새 DB 마이그레이션이나 새 환경 변수는 없습니다. Jira 연결에는 기존 OAuth 및 토큰 암호화 설정이 필요합니다.
