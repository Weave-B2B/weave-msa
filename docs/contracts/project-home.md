# 프로젝트 홈 조회·개인 설정

기존 GET /api/v1/projects의 페이지 응답과 기존 필드를 유지한다.

## 조회
- tab: ALL / IN_PROGRESS / COMPLETED / NEEDS_REVIEW / FAVORITES
- contractType: FIXED_PRICE / TIME_AND_MATERIAL (생략하면 전체)
- sort: RECENTLY_VIEWED(기본) / DEADLINE_ASC
- scope / customerName / keyword / period / page / size는 기존 계약을 유지한다.
- 모든 필터와 정렬을 전체 결과에 적용한 뒤 페이지를 나눈다.
- 최근 열람은 현재 회사 구성원의 last_viewed_at 내림차순이며, 기록이 없으면 등록일 내림차순·프로젝트 ID로 순서를 고정한다.
- 마감 임박순은 종료일 오름차순이며, 기한 미정은 마지막이다. 완료 프로젝트의 포함 여부는 탭에 따른다.
- 목록 Item에 favorite 및 lastViewedAt을 추가한다. 최근 열람을 ‘최근 갱신’으로 표시하지 않는다.

## 개인 설정
- PUT /api/v1/projects/{id}/favorite → 204
- DELETE /api/v1/projects/{id}/favorite → 204
- POST /api/v1/projects/{id}/views → 204
- 현재 회사 구성원별로 저장하며 역할·회사 ID를 요청 본문으로 받지 않는다.
- 같은 회사 목록에 보이는 프로젝트만 즐겨찾기할 수 있고, 열람 기록은 실제 프로젝트 조회 권한이 있어야 저장한다.
- VIEWER도 개인 설정은 저장할 수 있지만 프로젝트·요청 내용 수정 권한은 생기지 않는다.
- upsert로 중복 저장을 방지하며 즐겨찾기와 열람 시각은 서로 덮어쓰지 않는다.

## 지금 확인할 일
attention은 선택한 scope 안에서 현재 사용자가 조회 가능한 프로젝트를 기준으로 집계한다.
- needsReviewProjects: 확인 필요 요청이 1건 이상인 프로젝트 수
- assignedReviewRequests: 확인 필요 요청 중 담당자가 본인인 요청 수
- reanalysisRequests: needs_reanalysis=true인 열린 요청 수 (원인별 구분은 하지 않는다)
- requests: 대상 요청과 projectId / changeRequestId / title / assignedToMe / needsReview / needsReanalysis
- 확인 필요: CLOSED·CANCELLED 제외 후 RECEIVED·IN_REVIEW·REVIEWING, 또는 미확정·판단 보류 항목이 있거나 재분석 표시가 있는 요청
- 요청 수와 항목 수는 합치지 않는다.
- 기존 통합 수신함 GET /api/v1/change-requests를 Bearer + X-Company-Id로 호출하며, 모든 페이지를 조회한다. 프로젝트 ID는 100개씩 묶는다.
- 새 서비스 간 API·AI 출력 계약은 추가하지 않는다.
- 조회 실패는 attention.available=false와 null 건수로 표시한다. 실패를 0건으로 표시하지 않는다. NEEDS_REVIEW 탭은 이 경우 503으로 재시도를 안내한다.
- DB 연결을 잡은 채 change-service의 프로젝트 이름 재조회를 기다리지 않도록 목록·내보내기 집계는 긴 DB 트랜잭션 밖에서 수행한다.

## DB
project 스키마 V14__project_member_preferences.sql. 기존 파일은 수정하지 않는다.
ProjectMigrationVersionTest가 실제 클래스패스의 Flyway 버전 중복을 검사한다. dev 병합 후 clean test로 확인한다.
