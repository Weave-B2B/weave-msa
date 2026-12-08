## 기능 추가/수정

### 설명

수집 메일은 지금처럼 CR로 만들되, **의도 분류로 변경요청이 아닌 메일을 `DISMISSED`로 빼고 목록·통계에서 숨긴다.**

- 현재: 발신자 규칙 통과 → CR 생성 → Agent 1 분해 → function 0개면 `CLOSED`
- 문제
  - 변경요청 아닌 메일이 CR 목록·통계에 섞이고, 처리 완료 `CLOSED`와 구분 안 됨
  - function 여부만으론 일정·비기능·문서 변경 같은 실제 변경요청이 빠지고, 기능명이 언급된 단순 회신은 잡힘
  - 모든 메일에 Agent 1 분해 → 비용
- 변경 흐름
  ```
  발신자 규칙 통과 → CR 생성(RECEIVED) + request_source (현재와 동일)
    → 사전 필터(규칙) → 의도 분류(LLM)
    → 변경요청(확신 높음) : Agent 1 분해 → function 있으면 오케스트레이션, 0개면 CR 유지·오케스트레이션만 생략
      변경요청 아님        : DISMISSED (사유 저장, Agent 1 미실행)
      확신 낮음·분류 실패  : RECEIVED 유지 + 검토 필요 표시 (분해는 PM 판단)
  ```
- 원칙
  - 삭제하지 않음. `DISMISSED`는 상태만 되돌리면 원문·첨부·회신 이력 그대로 복원
  - function 개수는 종결 기준이 아니라 오케스트레이션 시작 기준
  - 회신: `DISMISSED` CR에 회신 오면 스레드 기준 재분류 → 변경요청이면 `RECEIVED`로 복원 후 분해 (기존 "CLOSED 재개" 규칙 대체)
  - 진행 중 CR 회신은 현재 규칙 유지 (분류 없이 원문 추가·재분석)
- 추후: 변경요청 아닌 메일 비중이 커지면 수신함 테이블 분리 검토 (`DISMISSED` 데이터 이관)

### 🗒 체크리스트

**msa (change-service, #85)**
- [ ] 🔥 마이그레이션 V11: `change_request`에 `intake_intent`, `intake_confidence`, `intake_reason`, `intake_review_required` 추가
- [ ] 🔥 `progress_status`에 `DISMISSED` 추가 → `CLOSED_STATUSES`(`ChangeRequestFacade`, `ReanalysisMarker`) 등 종결 상태 목록에 포함 여부 점검
- [ ] 🔥 `MailIngestService`: CR 생성 후 사전 필터(`Auto-Submitted`, `List-Unsubscribe`, noreply, 인용 제외 빈 본문) → ai-agent 분류 호출 → 결과에 따라 분해 요청 / `DISMISSED` / 검토 필요
- [ ] 🔥 `MailDecompositionListener`: function 0개 → `CLOSED` 분기 제거, 오케스트레이션만 생략. CLOSED 재개 분기를 `DISMISSED` 복원 흐름으로 교체
- [ ] 🔥 API: CR 목록 기본 `DISMISSED` 제외 + 필터 / 제외(`DISMISSED`) / 복원(`RECEIVED` + 분해 요청)
- [ ] 🔥 통계·대시보드 집계에서 `DISMISSED` 제외
- [ ] 🔥 기존 데이터: function 0개로 `CLOSED`된 GMAIL_AUTO CR 처리 방식 결정 (재분류 or 유지)
- [ ] 🔥 테스트(`MailIngestServiceTest`, `MailDecompositionListenerTest`) · `docs/gmail-ingestion.md` 갱신

**ai-agent (#137)**
- [ ] 🔥 의도 분류 동기 엔드포인트: 입력 제목·본문·발신자·스레드 요약(선택) / 출력 `intent`(변경요청·문의·단순회신·기타), `confidence`, `reason`
- [ ] 🔥 작은 모델, confidence 기준값 설정 분리
- [ ] 🔥 분류 eval 샘플 세트

**frontend (#101)**
- [ ] 🔥 CR 목록: "제외된 메일" 탭/필터, 검토 필요 표시
- [ ] 🔥 CR 상세: 제외 사유 표시, 제외·복원 버튼 (Figma 확인 후)

### 참고자료

- `docs/gmail-ingestion.md` (#111 현재 흐름)
- 관련 코드: `MailIngestService`, `MailDecompositionListener`, `ExternalMailIntakeFacade`, `ChangeRequestFacade`
- 후속과제 (c) 전환(Run의 Agent 1 결과를 `request_item`에 저장)과 겹치는 부분 있음 — 순서 결정 필요
