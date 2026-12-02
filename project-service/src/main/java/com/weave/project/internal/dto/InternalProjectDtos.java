package com.weave.project.internal.dto;

import java.time.LocalDate;
import java.util.Collection;
import java.util.UUID;

/** Project-service 내부 HTTP 창구의 요청·응답 DTO 모음. */
public final class InternalProjectDtos {
    private InternalProjectDtos() {
    }

    /** 파일·청크 ID 목록 조회 창구용 요청. */
    public record Ids(Collection<UUID> ids) {
    }

    public record RateVersions(UUID projectId, Collection<UUID> roleRateIds) {
    }

    /** 합의 참조 검증 창구용 요청. */
    public record References(UUID baselineId, UUID documentVersionId) {
    }

    /** 영향 워크북 최신성 검증 창구용 요청. */
    public record WorkbookRequest(UUID documentVersionId, String sha256) {
    }

    /** identity의 findCompanyId 창구용 응답. */
    public record Membership(UUID projectId, UUID companyId) {
    }

    /** 활성 기준선 존재 여부 창구용 응답. */
    public record ActiveBaseline(boolean active) {
    }

    /** 현재 기준선 ID 창구용 응답. */
    public record CurrentBaseline(UUID baselineId) {
    }

    /** 영향 워크북 현재 참조 창구용 응답. */
    public record Workbook(UUID documentVersionId, String sha256) {
    }

    /** 청크 단건 조회 창구용 응답. */
    public record ChunkId(UUID documentChunkId) {
    }

    /** 기준선 요약 조회 창구용 응답. */
    public record BaselineSummary(UUID baselineId, LocalDate baselineEffectiveDate) {
    }

    public record ContractReferences(String references) {
    }
}
