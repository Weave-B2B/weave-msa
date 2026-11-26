package com.weave.estimate.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EstimateEntityTest {

    private final OffsetDateTime now = OffsetDateTime.parse("2026-11-12T10:00:00Z");

    @Test
    @DisplayName("EstimateLine.create는 전달된 필드로 초기화되고 기본 상태는 DRAFT이다")
    void createEstimateLine_initialState() {
        UUID requestItemId = UUID.randomUUID();
        UUID roleRateId = UUID.randomUUID();
        UUID jobRoleId = UUID.randomUUID();

        EstimateLine line = EstimateLine.create(
                requestItemId,
                roleRateId,
                jobRoleId,
                "리뷰 사진 업로드 API",
                BigDecimal.valueOf(3.5),
                BigDecimal.valueOf(400000),
                BigDecimal.valueOf(600000),
                "기존 이미지 저장소 재사용",
                null,
                null,
                now
        );

        assertThat(line.getRequestItemId()).isEqualTo(requestItemId);
        assertThat(line.getRoleRateId()).isEqualTo(roleRateId);
        assertThat(line.getJobRoleId()).isEqualTo(jobRoleId);
        assertThat(line.getTask()).isEqualTo("리뷰 사진 업로드 API");
        assertThat(line.getEstimatedMd()).isEqualByComparingTo(BigDecimal.valueOf(3.5));
        assertThat(line.getInternalRateSnapshot()).isEqualByComparingTo(BigDecimal.valueOf(400000));
        assertThat(line.getSellingRateSnapshot()).isEqualByComparingTo(BigDecimal.valueOf(600000));
        assertThat(line.getAssumptions()).isEqualTo("기존 이미지 저장소 재사용");
        assertThat(line.getEstimateStatus()).isEqualTo("DRAFT");
        assertThat(line.getCreatedBy()).isNull();
        assertThat(line.getCreatedAt()).isEqualTo(now);
        assertThat(line.getConfirmedAt()).isNull();
        assertThat(line.getConfirmedBy()).isNull();
    }

    @Test
    @DisplayName("EstimateLine.update는 작업 내용, 공수, 직군, 수정 사유를 갱신한다")
    void updateEstimateLine() {
        EstimateLine line = EstimateLine.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "초기 작업",
                BigDecimal.valueOf(2.0),
                BigDecimal.valueOf(400000),
                BigDecimal.valueOf(600000),
                null,
                "DRAFT",
                null,
                now
        );

        UUID newJobRoleId = UUID.randomUUID();
        UUID newRoleRateId = UUID.randomUUID();

        line.update(
                "수정된 작업명",
                newJobRoleId,
                newRoleRateId,
                BigDecimal.valueOf(4.0),
                BigDecimal.valueOf(450000),
                BigDecimal.valueOf(650000),
                "외부 SDK 연동 추가",
                "PM 검토 후 공수 증액"
        );

        assertThat(line.getTask()).isEqualTo("수정된 작업명");
        assertThat(line.getJobRoleId()).isEqualTo(newJobRoleId);
        assertThat(line.getRoleRateId()).isEqualTo(newRoleRateId);
        assertThat(line.getEstimatedMd()).isEqualByComparingTo(BigDecimal.valueOf(4.0));
        assertThat(line.getInternalRateSnapshot()).isEqualByComparingTo(BigDecimal.valueOf(450000));
        assertThat(line.getSellingRateSnapshot()).isEqualByComparingTo(BigDecimal.valueOf(650000));
        assertThat(line.getAssumptions()).isEqualTo("외부 SDK 연동 추가");
        assertThat(line.getEstimateEditReason()).isEqualTo("PM 검토 후 공수 증액");
    }

    @Test
    @DisplayName("EstimateLine.confirm은 상태를 CONFIRMED로 변경하고 확인자와 시각을 기록한다")
    void confirmEstimateLine() {
        EstimateLine line = EstimateLine.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "작업명",
                BigDecimal.valueOf(1.5),
                BigDecimal.valueOf(400000),
                BigDecimal.valueOf(600000),
                null,
                "DRAFT",
                null,
                now
        );

        UUID pmId = UUID.randomUUID();
        OffsetDateTime confirmedAt = now.plusHours(2);

        line.confirm(pmId, confirmedAt);

        assertThat(line.getEstimateStatus()).isEqualTo("CONFIRMED");
        assertThat(line.getConfirmedBy()).isEqualTo(pmId);
        assertThat(line.getConfirmedAt()).isEqualTo(confirmedAt);
    }

    @Test
    @DisplayName("InternalApproval.createApproved는 상태가 APPROVED이고 결정 시각이 채워진다")
    void createApprovedInternalApproval() {
        UUID proposalVersionId = UUID.randomUUID();
        UUID pmId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();
        String hash = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";

        InternalApproval approval = InternalApproval.createApproved(
                proposalVersionId,
                pmId,
                requesterId,
                "PM 최종 산정 승인",
                hash,
                now
        );

        assertThat(approval.getProposalVersionId()).isEqualTo(proposalVersionId);
        assertThat(approval.getCompanyMemberId()).isEqualTo(pmId);
        assertThat(approval.getRequesterMemberId()).isEqualTo(requesterId);
        assertThat(approval.getInternalApprovalStatus()).isEqualTo("APPROVED");
        assertThat(approval.getApprovalReason()).isEqualTo("PM 최종 산정 승인");
        assertThat(approval.getApprovedContentHash()).isEqualTo(hash);
        assertThat(approval.getRequestedAt()).isEqualTo(now);
        assertThat(approval.getApprovalDecidedAt()).isEqualTo(now);
    }
}
