package com.weave.scope.dto;

import com.weave.scope.entity.enums.ScopeStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;
import java.util.UUID;

/**
 * C-09 범위 판단 확정 요청
 */
public record CreateJudgmentRequest(
        @NotNull
        ScopeStatus scopeStatus,

        // 선택 값이지만 보내면 공백만 있으면 안 됨
        @Pattern(regexp = "(?s).*\\S.*", message = "공백만 입력할 수 없습니다.")
        String judgmentReason,

        // 미전송 시 빈 목록으로 처리
        List<@NotNull UUID> evidenceIds
) {
}
