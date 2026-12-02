# Agent 1 제목·요약의 단독·Supervisor 저장 연결

## 동작

- 단독 Agent 1 결과와 Supervisor 결과 모두 `ChangeRequestFacade.updateSourceAnalysis`를 통해 원문의 제목·요약을 갱신한다. 기존 요청 목록의 `aiTitle`과 상세 원문의 `summary` 조회 API를 그대로 사용한다.
- 분석 시작 시 원문 ID와 `source_content_hash`를 서버가 확인해 입력 기록의 `source_ref`에 고정한다. 원문 본문과 수신 시각이 같은 대상이 하나가 아니면 임의로 고르지 않고 충돌로 거절한다.
- 단독 실행은 `ai_analysis.input_snapshot`, Supervisor는 `run_input.REQUEST_INPUT`에 참조를 저장한다. 원문 참조는 서버 전용 메타데이터이며 AI 요청 DTO에는 추가하지 않는다. 새 DB 컬럼·마이그레이션은 필요 없다.
- 단독 분석의 동기·비동기 진입점은 같은 원문 고정 방식을 사용한다. 결과 처리 시 최신 원문을 다시 선택하지 않는다.
- Supervisor는 유효한 Agent 1 완료 결과를 커밋하는 트랜잭션에서 제목·요약도 저장한다. 다른 에이전트·실패 결과·`ERROR` 결과는 원문을 갱신하지 않는다. 저장 실패는 결과·Run 상태·operation 기록과 함께 롤백된다.
- 원문 소속과 해시를 확인하며, 기존 제목 20자 제한과 빈 값으로 덮어쓰지 않는 규칙을 재사용한다. 같은 operation 재전송은 최초 응답을 반환하고 재반영하지 않는다.
- 목록 제목은 기존대로 **첫 원문** 기준이다. 새 회신의 제목을 첫 원문의 제목으로 바꾸지 않는다.

## 기존 기록과 호환

`source_ref`가 없는 기록은 저장돼 있는 최초 본문과 수신 시각으로만 원문을 확인한다. 현재 최신 원문으로 대체하지 않는다. 입력 기록이 없거나 원문을 하나로 확정할 수 없으면 다시 분석하도록 오류를 반환한다. 기존 기록 전체의 제목을 일괄 재생성하는 작업은 포함하지 않는다.

## 검증

- 시작 원문 고정, 새 회신 도착, 다른 변경 요청·해시 불일치, 모호한 이전 기록, 제목 길이·빈 값 처리.
- 단독 실행의 snapshot에는 원문 참조가 있으나 AI 전송 이벤트의 payload에는 없는지 확인.
- 실제 PostgreSQL에서 Run 결과와 원문 제목·요약 동시 저장, 목록 조회값, 중복 커밋, 원문 저장 실패 시 전체 롤백 확인.
- 최초 검증은 별도 임시 DB에서 수행했다.
관련 테스트: `SourceAnalysisReferenceTest`, `AiAnalysisSourceSnapshotTest`, `DecompositionResultHandlerTest`, `Agent1DecompositionServiceTest`, `RunCoordinationServicePersistenceTest`.

## 범위

기존 API 응답·프론트 화면은 유지한다. 실제 서비스 프론트를 Supervisor API에 연결하거나 배포 설정을 켜는 작업, 실제 LLM/운영 배포 검증은 이번 변경에 포함하지 않는다.
