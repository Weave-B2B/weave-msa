package com.weave.project.dto;

import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.service.WorkbookRateCardParser.CellIssue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 엑셀(IMPACT_WORKBOOK) 단가표 미리보기 및 확인 등록 DTO.
 */
public final class RateCardImportDtos {

    private RateCardImportDtos() {
    }

    public record PreviewRequest(
            @NotNull UUID documentVersionId
    ) {
    }

    public record ConfirmRequest(
            @NotNull UUID documentVersionId,
            @NotBlank String sourceSha256,
            @NotBlank String normalizedInputHash,
            UUID expectedCurrentRateCardVersionId,
            @NotBlank String operationId,
            boolean confirmZeroRates
    ) {
    }

    public record RoleRateDiff(
            JobRoleCode jobRoleCode,
            UUID jobRoleId,
            String jobRoleName,
            BigDecimal currentInternalRate,
            BigDecimal currentSellingRate,
            BigDecimal importedInternalRate,
            BigDecimal importedSellingRate,
            boolean changed,
            String note,
            RateGrade grade
    ) {
    }

    public record PreviewResponse(
            UUID documentVersionId,
            UUID documentId,
            Integer documentVersionNo,
            String documentTitle,
            String originalFilename,
            String sourceSha256,
            String normalizedInputHash,
            String status,
            boolean registerable,
            boolean canRegister,
            String permissionNotice,
            boolean unchanged,
            boolean scheduled,
            UUID currentRateCardVersionId,
            Integer currentRateCardVersionNo,
            RateCardResponse currentRateCard,
            UUID matchingRateCardVersionId,
            Integer matchingRateCardVersionNo,
            LocalDate rateEffectiveDate,
            BigDecimal hoursPerMd,
            String rateCurrency,
            List<RoleRateDiff> roleRates,
            List<CellIssue> errors,
            List<CellIssue> zeroRateWarnings
    ) {
    }

    public record ConfirmResponse(
            String status,
            UUID rateCardVersionId,
            Integer rateCardVersionNo,
            LocalDate rateEffectiveDate,
            BigDecimal hoursPerMd,
            String rateCurrency,
            UUID documentVersionId,
            String sourceSha256,
            String normalizedInputHash,
            UUID importHistoryId,
            boolean replayed
    ) {
    }
}
