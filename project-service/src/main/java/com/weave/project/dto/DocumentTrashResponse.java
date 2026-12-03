package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentType;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 휴지통 문서. usedInBaselineHistory면 과거 기준선 기록을 지키기 위해 완전 삭제할 수 없다 */
public record DocumentTrashResponse(UUID documentId, String documentTitle, String documentCode, DocumentType documentType,
                                    int versionCount, OffsetDateTime deletedAt, boolean usedInBaselineHistory) {
}
