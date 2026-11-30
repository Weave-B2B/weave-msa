package com.weave.project.dto;

import com.weave.project.entity.enums.JudgmentRole;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 화면 문서 메뉴 "판단 역할 변경" (기준 적용 ↔ 참고) — 새 기준선(#N+1)으로 기록한다.
 * 검토 중 ↔ 기준 적용은 문서 버전 승인 상태(A-34)로 바꾼다.
 */
public record BaselineDocumentRoleRequest(@NotNull JudgmentRole judgmentRole, @Size(max = 2000) String changeReason, Boolean confirmBaselineDocuments) {
    public boolean confirms() { return Boolean.TRUE.equals(confirmBaselineDocuments); }
}
