package com.weave.project.dto;

import java.util.UUID;

/** ProjectFacade.getFileSummaries: 첨부 파일 표시용 (B CR-04) */
public record FileSummary(
        UUID fileObjectId,
        String fileName,
        long fileSize,
        String contentType
) {
}
