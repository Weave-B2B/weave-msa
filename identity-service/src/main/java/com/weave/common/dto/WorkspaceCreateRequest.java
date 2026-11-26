package com.weave.common.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 온보딩 워크스페이스 생성.
 * usagePurpose는 "주로 어떤 업무에 사용하시나요?" 선택값(예: 고객사 프로젝트 관리)으로, 권한과 무관한 안내용 정보다.
 */
public record WorkspaceCreateRequest(
        @NotBlank @Size(max = 50) String companyName,
        @Size(max = 50) String usagePurpose
) {
}
