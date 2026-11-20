package com.weave.project.entity.enums;

/** 문서 색인 상태 (document_version.extraction_status) */
public enum ProcessingStatus {
    PENDING,
    /** 원본 저장 완료. 추출·청킹·임베딩 대상이 아니며 엑셀 값 검증 완료를 뜻하지 않는다. */
    STORED,
    READY,
    FAILED
}
