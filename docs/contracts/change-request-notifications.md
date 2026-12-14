# 신규 변경 요청 알림

사이드바 "변경 요청" 숫자·GNB 알림·수신함 NEW 표시에 쓴다. 현재 회사 구성원 기준으로 저장한다.

## 신규 기준
- 끝나지 않은(CLOSED·CANCELLED·DISMISSED 제외) 요청 중 다음 하나.
  - 회사 구성원이 된 뒤(identity `joined-at`) 등록되고 아직 열지 않았다.
  - 구성원이 된 뒤 들어온 메일 회신(`external_message_id` 있음)을 Agent 1이 분석해 마지막으로 연 뒤에 요청 항목을 추가·수정·철회했다(`request_source.item_changed_at`). 항목 변화가 없는 회신(인사 등)·직접 추가한 원문은 해당 없음.
- 휴지통 요청은 세지 않는다. 직접 등록(`POST /projects/{id}/change-requests`)한 요청은 등록자에게 읽음으로 저장한다(메일 수집은 해당 없음).

## API
- `PUT /api/v1/projects/{projectId}/change-requests/{changeRequestId}/view` → 204. 조회 권한 필요. 이미 있으면 읽은 시각을 갱신한다.
- `GET /api/v1/change-requests/new-count` → `200 {"count": n, "byProject": {"<projectId>": n}}`. 참여 중인 프로젝트 전체. `byProject`는 프로젝트별 신규 수 (신규 없는 프로젝트는 빠짐), `count`는 그 합.
- 목록(`GET /projects/{id}/change-requests`, `GET /change-requests`) Item에 `isNew`를 추가한다.

## 저장
- `change_request_view` (V13): 구성원·요청별 읽음 시각. 요청 완전 삭제 시 함께 지운다.
- `request_source.item_changed_at` (V14): 회신 분석이 항목을 바꾼 시각. 기존 회신은 항목이 나온 것만 수집 시각으로 채웠다.
