package com.weave.project.dto;

import java.util.UUID;

/**
 * 같은 이름 문서 확인 — 화면 "동일한 이름이 있어요". exists면 새 문서 대신 그 문서의 새 버전(A-13)으로 등록한다.
 *
 * @param nextDocumentVersionNo 새 버전으로 등록하면 받을 번호 (없으면 1)
 */
public record DocumentNameCheckResponse(
        boolean exists,
        UUID documentId,
        String documentCode,
        Integer latestDocumentVersionNo,
        int nextDocumentVersionNo
) {
}
