package com.weave.project.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A-18 새 기준선 생성 (#N → #N+1). 화면 "기준 수정하기"(기준 문서 재선택)와 "새로운 기준 생성"에서 쓴다.
 * documents는 새 기준선에 넣을 문서 "전체"다. 예전 형식인 documentVersionIds(모두 BASELINE)도 받는다.
 *
 * @param baselineEffectiveDate 기준 적용일. 비우면 오늘
 * @param changeReason          변경 사유 (화면에 입력칸이 없어 선택)
 * @param changeAgreementId     E 최종 합의로 만드는 경우 그 합의 ID (선택)
 * @param expectedCurrentBaselineId 화면이 변경안을 시작할 때 본 현재 기준선. 그 사이 바뀌었으면 거절(BASELINE_OUTDATED). 비우면 검사하지 않음
 */
public record BaselineCreateRequest(
        List<@NotNull @Valid BaselineDocumentInput> documents,
        List<@NotNull UUID> documentVersionIds,
        LocalDate baselineEffectiveDate,
        @Size(max = 2000) String changeReason,
        UUID changeAgreementId,
        Boolean confirmBaselineDocuments,
        UUID expectedCurrentBaselineId
) {
    public BaselineCreateRequest(List<BaselineDocumentInput> documents, List<UUID> documentVersionIds,
                                 LocalDate date, String reason, UUID agreement) { this(documents, documentVersionIds, date, reason, agreement, null, null); }
    public BaselineCreateRequest(List<BaselineDocumentInput> documents, List<UUID> documentVersionIds,
                                 LocalDate date, String reason, UUID agreement, Boolean confirm) { this(documents, documentVersionIds, date, reason, agreement, confirm, null); }
    public boolean confirms() { return Boolean.TRUE.equals(confirmBaselineDocuments); }
    /** documents가 있으면 그것을, 없으면 documentVersionIds를 BASELINE으로 */
    public List<BaselineDocumentInput> resolvedDocuments() {
        if (documents != null && !documents.isEmpty()) {
            return documents;
        }
        if (documentVersionIds != null) {
            return documentVersionIds.stream().map(id -> new BaselineDocumentInput(id, null)).toList();
        }
        return List.of();
    }
}
