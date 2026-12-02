# project-service 내부 API 계약

## project-service가 부르는 다른 서비스

project-service는 프로젝트 목록 요약의 미청구 금액을 위해 청구 서비스의 `POST /internal/v1/billing/projects/unbilled-summaries`를 호출한다. 주소는 `BILLING_SERVICE_BASE_URL`, timeout은 `BILLING_SERVICE_TIMEOUT`으로 설정한다. 주소가 없으면 미청구 목록을 빈 목록으로 반환하고, 연결 실패·timeout·4xx·5xx는 `PROJECT_EXTERNAL_NOT_CONNECTED`(503)으로 변환한다.

## 공통

모든 `/internal/**` 요청은 `X-Internal-Token`이 필요하다. `INTERNAL_SERVICE_TOKEN`은 project-service와 호출 서비스에 같은 값으로 설정하며, 비어 있으면 모든 요청을 거부한다. 누락·불일치는 `401`과 `{"code":"GLOBAL_UNAUTHORIZED","message":"내부 서비스 인증에 실패했습니다.","retryable":false}`다.

검증·assert·require 성공은 `204`이며 Facade 예외의 HTTP 상태와 `code`를 그대로 전달한다. `ProjectErrorCode`의 일반 업무 오류는 `400`, import 충돌은 `409`, 외부·원본 오류는 `503`이다. Optional 빈 결과는 오류가 아닌 `204`이며 호출자는 `Optional.empty()`로 처리한다. 5xx·연결 실패·timeout은 호출 서비스가 `503`으로 변환한다. enum은 문자열, 날짜는 ISO-8601이며 응답 필드는 추가만 한다. 호출 서비스 설정은 `PROJECT_SERVICE_BASE_URL`, `PROJECT_SERVICE_TIMEOUT`을 권장한다.

`POST /internal/v1/projects/{projectId}/baselines/from-agreement`는 `{previousBaselineId,changeAgreementId,agreementDocumentVersionId,baselineEffectiveDate,changeReason,requestedBy}`를 Facade의 `createBaselineFromAgreement`로 전달하고 기준선 생성 결과를 200으로 반환한다. 같은 `changeAgreementId`로 다시 부르면 처음 만든 기준선의 ID·버전·이전 기준선·문서 버전·생성 시각을 그대로 돌려준다. 합의 경로 이벤트는 `fromAgreement=true`이므로 project가 change-service를 다시 호출하지 않는다.

standalone project의 일반 기준선 변경은 `POST /internal/v1/change-requests/baseline-changed`를 BEFORE_COMMIT에 호출한다. 실패는 기준선 트랜잭션에 전파된다.

## 엔드포인트

추가 내부 API:

- `POST /internal/v1/projects/labels/query` — `{ids:[UUID...]}`를 받아 `{projectId:{projectId,projectName,customerName}}`를 반환한다.
- `GET /internal/v1/projects/{projectId}/baselines/{baselineId}/version` — 기준선 버전 번호를 반환하며 없으면 `204`다.
- `GET /internal/v1/projects/{projectId}/financial-context` — `{contractAmount,currency}`를 반환한다.
- `POST /internal/v1/projects/rate-versions/query` — `{projectId,roleRateIds:[UUID...]}`를 받아 `[{roleRateId,versionId,versionNo}]`를 반환한다. change 견적의 모놀리스 `ProjectFacade.findAppliedRateVersions` 대응이다.
- `findBaselineVersionNo`, `findAppliedRateVersions`, `financialBasis`, `financialContext`는 내부 API로 제공한다. `lockProjectForUpdate`, `lockFinancialContext`는 다른 서비스 트랜잭션에서 project DB 행을 잠글 수 없으므로 제공하지 않는다. CR 순번·정산 잠금 대안은 각각 #22·#23에서 정한다.

문서 검토 내부 API:

- `GET /internal/v1/document-reviews/{reviewId}/source` — AI가 가져갈 원문 입력을 200으로 반환한다.
- `GET /internal/v1/document-reviews/{reviewId}/project` — `{projectId}`를 반환한다. 없는 검토는 404다. change-service의 AI 분석 대상 권한 확인용이다.
- `POST /internal/v1/document-reviews/{documentReviewId}/ai-result` — `{aiAnalysisId,output}`을 받아 결과를 반영한다. 형식 오류는 400이며, 이미 findings가 저장된 재전송은 성공(204)으로 무시한다.
- `POST /internal/v1/document-reviews/ai-failures` — `{aiAnalysisId,errorCode,retryable}`을 받아 실패 상태를 반영한다.

change-service의 `POST /internal/v1/judgments/document-refs/query`를 호출할 때는 먼저 해당 문서 버전의 모든 `document_chunk`를 읽고 `{projectId,documentChunkIds}`로 전달한다. change 응답의 판정 참조에 project가 `documentVersionId`, `heading`, `pageNumber`를 채우고, `crNumber`, `requestItemId`, `pageNumber`, `documentChunkId` 순으로 정렬한다. 청크가 없으면 change를 호출하지 않고 빈 목록을 반환한다.

change-service는 project 반영이 성공한 뒤에만 ai_analysis를 완료 처리하고, project의 5xx·연결 실패 시 완료 처리 없이 재시도한다.

각 정상 예시는 목 서버가 그대로 반환할 수 있는 JSON이다. 검증 성공은 본문 없는 `204`다.

| 메서드 | 경로 | 호출 창구 → Facade | 정상 응답 예시 | 대표 오류 예시 |
|---|---|---|---|---|
| POST | `/internal/v1/projects/{projectId}/job-roles/{jobRoleId}/validate` | billing `validateJobRole` → `validateActualEffortJobRole` | `204` | `{"code":"PROJECT_JOB_ROLE_NOT_IN_PROJECT","message":"프로젝트 회사의 직무가 아닙니다.","retryable":false}` |
| POST | `/internal/v1/projects/{projectId}/acceptance-evidence/validate` | billing `validateAcceptanceEvidenceFiles` → `validateAcceptanceEvidenceFiles` | `204` | `{"code":"PROJECT_FILE_PROJECT_MISMATCH","message":"다른 프로젝트의 파일입니다.","retryable":false}` |
| POST | `/internal/v1/projects/{projectId}/billing-evidence/validate` | billing `validateBillingEvidenceFiles` → `validateBillingEvidenceFiles` | `204` | `{"code":"PROJECT_FILE_NOT_FOUND","message":"파일을 찾을 수 없습니다.","retryable":false}` |
| GET | `/internal/v1/projects/{projectId}/require` | Change `requireProject` → `requireProject` | `204` | `{"code":"PROJECT_NOT_FOUND","message":"프로젝트를 찾을 수 없습니다.","retryable":false}` |
| POST | `/internal/v1/projects/{projectId}/request-attachments/validate` | Change `validateRequestAttachments` → `validateRequestAttachments` | `204` | `{"code":"PROJECT_FILE_PURPOSE_MISMATCH","message":"용도가 맞지 않는 파일입니다.","retryable":false}` |
| POST | `/internal/v1/projects/{projectId}/agreement-evidence/validate` | Change `validateAgreementEvidenceFiles` → `validateAgreementEvidenceFiles` | `204` | `{"code":"PROJECT_FILE_TYPE_NOT_ALLOWED","message":"PDF 파일만 올릴 수 있습니다.","retryable":false}` |
| POST | `/internal/v1/projects/files/query` | Change `getFileSummaries` → `getFileSummaries` | `{"...001":{"fileObjectId":"...001","fileName":"evidence.pdf","fileSize":12,"contentType":"application/pdf"}}` | `{"code":"GLOBAL_INVALID_INPUT","message":"요청이 올바르지 않습니다.","retryable":false}` |
| GET | `/internal/v1/projects/{projectId}/membership` | identity `findCompanyId` → `findMembershipContext` | `{"projectId":"00000000-0000-0000-0000-000000000001","companyId":"00000000-0000-0000-0000-000000000002"}` | `204` |
| GET | `/internal/v1/projects/{projectId}/baseline/active` | Change `hasActiveBaseline` → `hasActiveBaseline` | `{"active":true}` | `GLOBAL_UNAUTHORIZED` JSON |
| GET | `/internal/v1/projects/{projectId}/baseline/current` | Change `getCurrentBaselineId` → `getCurrentBaselineId` | `{"baselineId":"00000000-0000-0000-0000-000000000003"}` | `{"code":"PROJECT_BASELINE_NOT_FOUND","message":"기준선을 찾을 수 없습니다.","retryable":false}` |
| POST | `/internal/v1/projects/{projectId}/agreement-references/validate` | Change `validateAgreementReferences` → `validateAgreementReferences` | `204` | `{"code":"PROJECT_DOCUMENT_VERSION_NOT_FOUND","message":"문서 버전을 찾을 수 없습니다.","retryable":false}` |
| POST | `/internal/v1/projects/{projectId}/impact-workbook/assert-current` | Estimate/Run `assertImpactWorkbookCurrent` → `assertImpactWorkbookCurrent` | `204` | `{"code":"GLOBAL_INVALID_INPUT","message":"일정·공수 자료가 변경되었습니다. 재산정 후 검토해주세요.","retryable":false}` |
| GET | `/internal/v1/projects/{projectId}/rate-cards/{rateCardVersionId}` | Estimate/Run `findRateCardById` → `findRateCardById` | 단가표 JSON | `PROJECT_NOT_FOUND` JSON |
| GET | `/internal/v1/projects/{projectId}/rate-cards/current` | Estimate/Run `findCurrentRateCard` → `findCurrentRateCard` | 단가표 JSON | `204` |
| GET | `/internal/v1/projects/rate-cards/by-role-rate/{roleRateId}` | Estimate `findRateCardByRoleRateId` → `findRateCardByRoleRateId` | 단가표 JSON | `PROJECT_RATE_CARD_NOT_FOUND` JSON |
| GET | `/internal/v1/projects/{projectId}/job-roles` | Estimate `getJobRolesByProject` → `getJobRolesByProject` | `[{"jobRoleId":"...007","jobRoleCode":"BE","jobRoleName":"Backend"}]` | `PROJECT_NOT_FOUND` JSON |
| GET | `/internal/v1/projects/{projectId}/impact-workbook/current` | Run `findCurrentImpactWorkbook` → `findCurrentImpactWorkbook` | `{"documentVersionId":"...004","sha256":"abc123"}` | `204` |
| POST | `/internal/v1/projects/document-chunks/query` | Scope `getChunks` → `getChunks` | ChunkView Map JSON | `GLOBAL_UNAUTHORIZED` JSON |
| GET | `/internal/v1/projects/document-chunks/find?documentVersionId={id}&paragraphRef=1.1&pageNumber=1` | Scope `findChunk` → `findChunk` | `{"documentChunkId":"...008"}` | `204` |
| GET | `/internal/v1/projects/baselines/{baselineId}/summary` | Scope `getBaselineSummary` → `getBaselineSummary` | `{"baselineId":"...003","baselineEffectiveDate":"2026-01-01"}` | `{"code":"PROJECT_BASELINE_NOT_FOUND","message":"기준선을 찾을 수 없습니다.","retryable":false}` |

파일 조회 요청은 `{"ids":["00000000-0000-0000-0000-000000000001"]}`이고 응답 필드는 `fileObjectId,fileName,fileSize,contentType`이다. ChunkView는 `documentChunkId,chunkText,pageNumber,paragraphRef,startOffset,endOffset,documentVersionId,documentVersionNo,documentId,documentTitle,documentType,baselineIds`를 포함한다. 단가표는 `rateCardVersionId,rateCardVersionNo,rateEffectiveDate,hoursPerMd,rateCurrency,roleRates,createdAt,createdBy`와 `roleRates[].{roleRateId,jobRoleId,jobRoleCode,jobRoleName,internalRate,sellingRate}`를 포함한다.

`/internal/v1/projects/{id}/rate-card`, `/internal/v1/projects/{id}/impact-workbook`, `/internal/v1/rate-cards/{id}`, `/internal/v1/baselines/**`, `/internal/v1/document-versions/**`는 기존 AI 전용 경로이며 이 계약과 겹치지 않는다. `/internal/v1/projects/{projectId}/company`는 `/membership`과 중복되어 삭제했다.
단가표 내부 응답의 `roleRates` 항목에는 `grade`가 추가된다. 값은 `UNSPECIFIED`, `JUNIOR`, `MID`, `SENIOR` 중 하나다.

`GET /internal/v1/projects/{projectId}/baselines/{baselineId}/contract-references`는 기준선의 계약·BASELINE 역할 문서를 `제목 (문서코드 v버전)` 형식으로 줄바꿈 연결한 JSON 레코드 `{"references":"..."}`로 반환한다. 프로젝트에 속하지 않는 기준선은 `PROJECT_BASELINE_NOT_FOUND`다. 사용자 권한은 확인하지 않는다. 부르는 서비스가 먼저 사용자의 프로젝트 접근을 확인해야 한다(change의 PDF 생성은 협의안 조회에서 identity 프로젝트 접근 확인을 거친 뒤 부른다).
