package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * change_request — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(
        name = "change_request",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_change_request_project_cr_number",
                        columnNames = {"project_id", "cr_number"}
                )
        }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "change_request_id", nullable = false, updatable = false)
    private UUID changeRequestId;

    // 검토 버전과 별개인 동시 수정 충돌 감지용 값이다.
    @Version
    @Column(name = "lock_version", nullable = false)
    private Long lockVersion;

    // 다른 파트의 엔티티는 UUID로만 참조한다.
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    // 담당 회사 구성원 ID. 미배정 상태는 null을 허용한다.
    @Column(name = "company_member_id")
    private UUID companyMemberId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "review_version_id")
    private ReviewVersion reviewVersion;

    @Column(name = "cr_number", nullable = false, length = 100)
    private String crNumber;

    @Column(name = "change_request_title", nullable = false, length = 500)
    private String changeRequestTitle;

    @Column(name = "priority", nullable = false, length = 30)
    private String priority;

    @Column(name = "progress_status", nullable = false, length = 30)
    private String progressStatus;

    @Column(name = "needs_reanalysis", nullable = false)
    private Boolean needsReanalysis;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성자 회사 구성원 ID. 엔티티 관계로 매핑하지 않는다.
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    // 휴지통으로 옮긴 시각·회사 구성원. 둘 다 null이면 휴지통에 없다
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "deleted_by")
    private UUID deletedBy;

    // 수집 메일 의도 분류 결과 (#85). 수동 등록 CR은 null
    @Column(name = "intake_intent", length = 30)
    private String intakeIntent;

    @Column(name = "intake_confidence")
    private Double intakeConfidence;

    @Column(name = "intake_reason", length = 500)
    private String intakeReason;

    // 분류 확신이 낮거나 분류에 실패해 사람이 판단해야 함
    @Column(name = "intake_review_required", nullable = false)
    private boolean intakeReviewRequired;

    @Column(name = "intake_masking_status", length = 16)
    private String intakeMaskingStatus;

    public void recordIntakeMaskingStatus(String status) {
        intakeMaskingStatus = switch (status == null ? "" : status) {
            case "MASKED", "CHECKED", "HELD", "OFF", "UNKNOWN" -> status;
            default -> null;
        };
    }

    // 메일 자동 수집 CR의 오케스트레이션 자동 시작 실패 사유 (#90). 실패가 없거나 이후 시작에 성공하면 null
    @Column(name = "auto_start_failure_reason", length = 500)
    private String autoStartFailureReason;

    /**
     * 신규 변경 요청을 생성한다.
     *
     * initialProgressStatus, createdAt, createdBy는
     * 클라이언트 입력이 아닌 서버 기준 값으로 전달한다.
     */
    public static ChangeRequest create(
            UUID projectId,
            UUID assigneeMemberId,
            String crNumber,
            String title,
            String priority,
            String initialProgressStatus,
            OffsetDateTime createdAt,
            UUID createdBy
    ) {
        ChangeRequest changeRequest = new ChangeRequest();
        changeRequest.projectId = projectId;
        changeRequest.companyMemberId = assigneeMemberId;
        changeRequest.crNumber = crNumber;
        changeRequest.changeRequestTitle = title;
        changeRequest.priority = priority;
        changeRequest.progressStatus = initialProgressStatus;
        changeRequest.needsReanalysis = false;
        changeRequest.createdAt = createdAt;
        changeRequest.createdBy = createdBy;

        return changeRequest;
    }

    /**
     * 전달된 기본 정보만 수정한다.
     * 담당자 배정 해제는 unassignAssignee로 명시한다.
     */
    public void updateBasicInformation(
            String title,
            String priority,
            UUID assigneeMemberId,
            boolean unassignAssignee
    ) {
        if (title != null) {
            this.changeRequestTitle = title;
        }

        if (priority != null) {
            this.priority = priority;
        }

        if (unassignAssignee) {
            this.companyMemberId = null;
        } else if (assigneeMemberId != null) {
            this.companyMemberId = assigneeMemberId;
        }
    }

    /** 현재 검토 버전만 변경한다. 다른 업무 상태는 변경하지 않는다. */
    public void changeCurrentReviewVersion(ReviewVersion reviewVersion) {
        if (reviewVersion == null
                || !changeRequestId.equals(
                        reviewVersion.getChangeRequest().getChangeRequestId())
                || !projectId.equals(reviewVersion.getProjectId())) {
            throw new IllegalArgumentException("검토 버전의 소속이 올바르지 않습니다.");
        }
        this.reviewVersion = reviewVersion;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    /** 휴지통으로 옮긴다 */
    public void delete(UUID memberId, OffsetDateTime at) {
        this.deletedAt = at;
        this.deletedBy = memberId;
    }

    /** 휴지통에서 복원한다 */
    public void restore() {
        this.deletedAt = null;
        this.deletedBy = null;
    }

    public void markNeedsReanalysis() {
        needsReanalysis = true;
    }

    /** 자동 시작 실패 사유를 남긴다 (#90) */
    public void recordAutoStartFailure(String reason) {
        String value = reason == null || reason.isBlank() ? "AI 분석을 자동으로 시작하지 못했습니다." : reason.strip();
        this.autoStartFailureReason = value.length() <= 500 ? value : value.substring(0, 500);
    }

    public void clearAutoStartFailure() {
        this.autoStartFailureReason = null;
    }

    /** 현재 입력과 일치하는 분석의 완료를 확인한 경우에만 호출한다. */
    public void clearNeedsReanalysis() {
        needsReanalysis = false;
    }

    /** 진행 상태 변경 (자동 수집 CR의 종결·재개 등). 값 검증은 호출하는 쪽에서 한다 */
    public void changeProgressStatus(String progressStatus) {
        if (progressStatus == null || progressStatus.isBlank() || progressStatus.length() > 30) {
            throw new IllegalArgumentException("진행 상태가 올바르지 않습니다.");
        }
        this.progressStatus = progressStatus;
    }

    /** 수집 메일 분류 결과 기록. intent가 null이면 분류 실패 */
    public void recordIntake(String intent, Double confidence, String reason, boolean reviewRequired) {
        this.intakeIntent = intent;
        this.intakeConfidence = confidence;
        this.intakeReason = reason == null || reason.length() <= 500 ? reason : reason.substring(0, 500);
        this.intakeReviewRequired = reviewRequired;
    }

    /** 사람이 분류를 확인함 (변경요청 확정 또는 제외) */
    public void confirmIntake() {
        this.intakeReviewRequired = false;
    }
}
