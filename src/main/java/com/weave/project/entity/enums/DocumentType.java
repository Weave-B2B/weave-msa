package com.weave.project.entity.enums;

/** 문서 유형 (document.document_type). 선언 순서 = 기준선 문서 우선순위 */
public enum DocumentType {
    CHANGE_ORDER("CO", DocumentCategory.AGREEMENT_APPROVAL),
    CONTRACT("CTR", DocumentCategory.CONTRACT_SCOPE),
    SOW("SOW", DocumentCategory.CONTRACT_SCOPE),
    FUNCTIONAL_SPEC("FSP", DocumentCategory.PLANNING_SPEC),
    QUOTATION("QUO", DocumentCategory.ESTIMATE_COST),
    /** 승인 증빙 (M-02) — 고객 검수 회신·승인 메일 등 */
    APPROVAL_EVIDENCE("APV", DocumentCategory.AGREEMENT_APPROVAL),
    /** 구조화된 영향 산정 입력. 계약 기준선·문서 검색·임베딩에서 제외한다. */
    IMPACT_WORKBOOK("IMP", DocumentCategory.ESTIMATE_COST),
    OTHER("DOC", DocumentCategory.OTHER);

    /** 문서 코드 앞자리 (예: CTR-001) */
    private final String codePrefix;
    private final DocumentCategory category;

    DocumentType(String codePrefix, DocumentCategory category) {
        this.codePrefix = codePrefix;
        this.category = category;
    }

    public String codePrefix() {
        return codePrefix;
    }

    public DocumentCategory category() {
        return category;
    }

    public boolean isImpactOnly() { return this == IMPACT_WORKBOOK; }
}
