package com.weave.project.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * 현재 기준에 문서 추가 — 화면 "현재 버전에 적용" / "등록된 문서 불러오기 → 선택 문서 추가".
 * 기준선 이력을 남기려고 현재 기준선을 고치지 않고 새 기준선(#N+1 = 현재 문서 + 추가 문서)을 만든다.
 * 같은 문서의 다른 버전이 있으면 새 버전으로 바뀐다.
 *
 * @param baselineEffectiveDate 비우면 현재 기준선의 적용일을 이어받는다
 */
public record BaselineDocumentsAddRequest(
        @NotEmpty List<@NotNull @Valid BaselineDocumentInput> documents,
        LocalDate baselineEffectiveDate,
        @Size(max = 2000) String changeReason, Boolean confirmBaselineDocuments
) {
    public boolean confirms() { return Boolean.TRUE.equals(confirmBaselineDocuments); }
}
