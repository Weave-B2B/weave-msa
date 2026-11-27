package com.weave.project.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 기준선 변경 이벤트 — A파트가 발행, B파트(변경 요청 재분석 표시)가 구독.
 *
 * <p>새 기준선이 만들어질 때마다 발행한다 (A-18, A-12·A-13 baselineChange, E 합의 후 기준선 생성 모두 포함).
 * 기준선을 만든 트랜잭션 안에서 발행되므로, 구독 측은
 * {@code @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)}로 받아
 * 같은 트랜잭션에서 처리한다. 구독 측에서 예외가 나면 기준선 변경도 함께 롤백된다.</p>
 *
 * <p>MSA로 분리하면 같은 필드를 SQS 메시지로 보낸다.</p>
 *
 * @param projectId            기준선이 바뀐 프로젝트
 * @param previousBaselineId   이전 ACTIVE 기준선 (첫 기준선이면 null)
 * @param newBaselineId        새 ACTIVE 기준선
 * @param newBaselineVersionNo 새 기준선 버전 번호
 * @param changedBy            변경한 구성원 (company_member)
 * @param changedAt            변경 시각 (UTC)
 */
public record BaselineChangedEvent(
        UUID projectId,
        UUID previousBaselineId,
        UUID newBaselineId,
        Integer newBaselineVersionNo,
        UUID changedBy,
        OffsetDateTime changedAt,
        boolean fromAgreement
) {
    public BaselineChangedEvent(UUID projectId, UUID previousBaselineId, UUID newBaselineId, Integer newBaselineVersionNo,
                                UUID changedBy, OffsetDateTime changedAt) {
        this(projectId, previousBaselineId, newBaselineId, newBaselineVersionNo, changedBy, changedAt, false);
    }
}
