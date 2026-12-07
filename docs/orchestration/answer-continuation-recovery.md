# 확인 질문 답변과 이어 실행 복구

답변 영수증과 실행 재개 의도를 구분한다. 동일 답변 operation의 replay는 답변을 다시 저장하거나 dispatch하지 않는다.

## 저장과 복구

- `V10__run_continuation.sql`이 `change.run_continuation`을 추가한다. 차단 질문의 마지막 답변이 RUNNING으로 전환될 때 같은 트랜잭션에서 재개 의도를 기록한다. 비차단 초안 질문의 답변은 자동 재분석을 만들지 않는다.
- 명시적 resume·reanalyze도 같은 트랜잭션에 기록하고, 일반 execute는 dispatch 전에 의도 존재를 보장한다. operation replay는 재개 의도의 generation을 갱신하지 않는다.
- 복구 작업은 기본 10초 간격, 새 의도는 15초 뒤부터 확인한다. 실행 중인 lease에는 dispatch하지 않고 30초 뒤 다시 조회한다. 질문·보류·최종 검토·완료·실패는 변경하지 않고 해당 의도만 종료한다.
- 실행 가능한 ready 상태만 최신 서버 revision으로 dispatch한다. HTTP 202나 SQS 발행 성공을 최종 완료로 간주하지 않는다. 다음 관측에서 실제 대기/종료를 확인할 때까지 의도를 유지한다.
- 여러 MSA 인스턴스는 DB의 조건부 claim으로 경합한다. claim은 120초 뒤 회수할 수 있다. 답변이나 명시적 재개가 새 generation을 만들면 이전 claim의 정리/재시도는 새 의도를 지우지 못한다.
- 외부 통신 동안 DB 트랜잭션/행 잠금을 유지하지 않는다. 실패는 30초부터 최대 300초까지 backoff하며 예외 클래스만 기록한다. 답변 원문·서비스 토큰을 로그/복구 테이블에 저장하지 않는다.

설정은 `app.ai.continuation-recovery-enabled`(기본 true), `app.ai.continuation-recovery-ms`(기본 10000)이다. 복구는 새로운 사용자 승인이나 실패/PM hold 해제를 대신하지 않는다. 기존 권한 검사, revision, lease fencing 및 최종 승인 계약을 유지한다.

## 혼합 AI 버전의 읽기 계약

새 AI는 내부 요청에 `X-Run-Coordination-Features: answer-supplement-v1`을 보낸다. 내부 GET `/coordination` 응답은 같은 헤더로 지원 기능을 알린다.

- 기능을 요청한 reader는 `question_hold`, `questions[].answer_history`를 포함한 전체 상태를 읽는다.
- 헤더 없는 reader에는 위 두 확장 필드만 제거한 복사본을 반환한다. DB 원본은 변경하지 않는다.
- 구 reader의 POST `/coordination`에서는 생략된 확장 필드를 현재 DB 상태에서 복원한 뒤 기존 질문/답변 불변 검사를 수행한다. 명시적 이력 변경은 여전히 거절한다. 알려진 구 unknown hold 문구 재생은 기존 소유권을 유지한다.
- 새 AI는 supplement 쓰기 전에 backend 지원 헤더를 확인한다. 미지원 서버에 일반 답변으로 바꿔 보내지 않는다.

이 헤더는 신뢰된 내부 reader의 기능 선언이다. 사용자 인증·인가를 대체하지 않는다. 구 AI의 미지원 supplement=true는 계속 거절되며, 임의의 모든 과거 버전과 호환된다는 뜻은 아니다.

## 적용과 운영

1. MSA의 V10 마이그레이션 및 호환 응답을 먼저 적용한다.
2. AI API와 SQS worker를 함께 갱신한다. API만 바꾸고 worker를 구 버전에 남기지 않는다.
3. FE의 ready 재진입 복구를 적용한다. 이미지 게시와 실행 프로세스 전환을 각각 확인한다.

실패 진단은 run ID, generation, attempts, next_attempt_at, claim_until, last_error로 연결한다. 오래된 RUNNING 전체를 임의로 의도로 바꾸지 않는다. 업데이트 전에 멈춘 실행은 최신 상태 조회 후 기존 continue 진입점으로 의도를 등록한다. 실제 고객 답변/단가표를 바꾸는 방식으로 복구하지 않는다.

이 설계는 적어도 한 번의 재개 요청과 최신 상태 재판단을 사용한다. 네트워크 장애·프로세스 정지 중복 요청 자체나 외부 모델 비용의 exactly-once를 보장하지 않는다. DB fencing과 대기 상태 검사가 중복 결과 저장 및 사람 승인 우회를 막는다. DB가 살아 있고 복구 작업과 필요한 API/worker가 다시 사용 가능해져야 진행할 수 있다.

V10과 호환 reader를 제거하는 rollback은 새 확장 상태/진행 중 의도에 영향을 준다. 단순히 새 필드를 삭제하거나 구 reader로 일괄 교체하지 말고 해당 run의 계약과 대기를 확인한다. 초기 run 생성과 최초 execute 사이의 공백, 기존 UI의 화면 내 취소를 서버 취소로 전환하는 작업은 이 변경의 범위가 아니다.
