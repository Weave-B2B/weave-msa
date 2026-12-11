package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentSubtype;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** 자동 등록 되돌리기 — 잘못 붙은 버전을 새 문서로 분리하거나 다른 문서로 옮긴다 */
public final class DocumentVersionMoveDtos {

    private DocumentVersionMoveDtos() {
    }

    /** 비우면 원래 문서의 제목·세부 유형을 쓴다 */
    public record SplitRequest(@Size(max = 500) String documentTitle, DocumentSubtype documentSubtype) {
    }

    /** 자동 등록 결과 [수정] — 비운 값은 그대로 둔다 */
    public record EditRequest(@Size(max = 500) String documentTitle, DocumentSubtype documentSubtype) {
    }

    public record MoveRequest(@NotNull UUID targetDocumentId) {
    }

    public record MoveResponse(UUID documentId, UUID documentVersionId, int documentVersionNo,
                               UUID sourceDocumentId, boolean sourceDeleted) {
    }
}
