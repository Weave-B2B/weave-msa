package com.weave.project.dto;

import java.util.UUID;

/** 다른 도메인이 계산 컨텍스트에 고정하는 현재 승인 일정 자료의 식별자. */
public record ImpactWorkbookReference(UUID documentVersionId, String sha256) {}
