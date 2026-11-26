package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 엑셀(IMPACT_WORKBOOK) 단가표 등록·연결 이력.
 * 하나의 공식 단가표 버전에 여러 주간 엑셀 출처(document_version_id)를 연결할 수 있다.
 */
@Entity
@Table(name = "rate_card_import_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RateCardImportHistory {

    public static final String STATUS_REGISTERED = "REGISTERED";
    public static final String STATUS_UNCHANGED = "UNCHANGED";
    public static final String STATUS_SCHEDULED = "SCHEDULED";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "import_history_id", nullable = false, updatable = false)
    private UUID importHistoryId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "document_version_id", nullable = false, updatable = false)
    private UUID documentVersionId;

    @Column(name = "source_sha256", nullable = false, updatable = false, length = 64)
    private String sourceSha256;

    @Column(name = "normalized_input_hash", nullable = false, updatable = false, length = 64)
    private String normalizedInputHash;

    @Column(name = "rate_card_version_id", nullable = false, updatable = false)
    private UUID rateCardVersionId;

    @Column(name = "operation_id", nullable = false, updatable = false, length = 255)
    private String operationId;

    @Column(name = "import_status", nullable = false, updatable = false, length = 30)
    private String importStatus;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    public static RateCardImportHistory create(
            UUID projectId,
            UUID companyId,
            UUID documentVersionId,
            String sourceSha256,
            String normalizedInputHash,
            UUID rateCardVersionId,
            String operationId,
            String importStatus,
            UUID createdBy
    ) {
        RateCardImportHistory h = new RateCardImportHistory();
        h.projectId = projectId;
        h.companyId = companyId;
        h.documentVersionId = documentVersionId;
        h.sourceSha256 = sourceSha256;
        h.normalizedInputHash = normalizedInputHash;
        h.rateCardVersionId = rateCardVersionId;
        h.operationId = operationId;
        h.importStatus = importStatus;
        h.createdBy = createdBy;
        h.createdAt = BusinessTime.now();
        return h;
    }
}
