package com.weave.project.entity.enums;

/**
 * 문서 세부 유형 (document.document_subtype) — Figma 05-1 v1.2 문서 분류(대분류 6 · 세부 유형 18) + 일정·공수 자료.
 * 문서 자동 등록에서 변경요청서·검수·결함 기록 2종을 더해 20종이다 (맞는 칸이 없어 요청서를 승인서로 고르던 문제).
 * 저장·검색·AI는 기존 {@link DocumentType}을 그대로 쓰고, 세부 유형은 화면 분류용이다 (#126, 정책 2).
 * 세부 유형은 반드시 자기 documentType과 함께 쓴다.
 */
public enum DocumentSubtype {
    CONTRACT("계약·합의", "계약서", DocumentType.CONTRACT),
    AMENDMENT("계약·합의", "변경계약서", DocumentType.CHANGE_ORDER),
    SUPPLEMENTARY_AGREEMENT("계약·합의", "부속합의서", DocumentType.CHANGE_ORDER),
    STATEMENT_OF_WORK("과업·명세", "과업지시서", DocumentType.SOW),
    REQUIREMENTS_DEFINITION("과업·명세", "요구사항정의서", DocumentType.FUNCTIONAL_SPEC),
    FUNCTIONAL_SPEC("과업·명세", "기능명세서", DocumentType.FUNCTIONAL_SPEC),
    SCREEN_DESIGN("과업·명세", "화면설계서", DocumentType.FUNCTIONAL_SPEC),
    QUOTATION("금액·견적", "견적서", DocumentType.QUOTATION),
    COST_BREAKDOWN("금액·견적", "산출내역서", DocumentType.QUOTATION),
    CONTRACT_AMOUNT("금액·견적", "계약금액 관련 문서", DocumentType.QUOTATION),
    /** 고객의 변경 요청. 합의·승인이 아니므로 계약 근거(CHANGE_ORDER·APPROVAL_EVIDENCE)로 쓰지 않는다 */
    CHANGE_REQUEST("승인·검수", "변경요청서", DocumentType.OTHER),
    CHANGE_APPROVAL("승인·검수", "변경승인서", DocumentType.APPROVAL_EVIDENCE),
    APPROVAL_CONFIRMATION("승인·검수", "승인 확인서", DocumentType.APPROVAL_EVIDENCE),
    ACCEPTANCE_CONFIRMATION("승인·검수", "검수확인서", DocumentType.APPROVAL_EVIDENCE),
    /** 검수 결과·결함 목록. 검수 완료 증빙(검수확인서)과 구별한다 */
    INSPECTION_DEFECT_RECORD("회의·보고", "검수·결함 기록", DocumentType.OTHER),
    MEETING_MINUTES("회의·보고", "회의록", DocumentType.OTHER),
    WORK_REPORT("회의·보고", "업무보고서", DocumentType.OTHER),
    REQUIREMENTS_REVIEW_REPORT("회의·보고", "요구사항 검토 보고서", DocumentType.OTHER),
    REFERENCE("기타·참고", "참고자료", DocumentType.OTHER),
    CUSTOMER_MATERIAL("기타·참고", "고객 전달 자료", DocumentType.OTHER),
    UNCLASSIFIED("기타·참고", "미분류 자료", DocumentType.OTHER),
    IMPACT_WORKBOOK("금액·견적", "일정·공수 자료", DocumentType.IMPACT_WORKBOOK);

    private final String group;
    private final String label;
    private final DocumentType documentType;

    DocumentSubtype(String group, String label, DocumentType documentType) {
        this.group = group;
        this.label = label;
        this.documentType = documentType;
    }

    public String group() { return group; }

    public String label() { return label; }

    public DocumentType documentType() { return documentType; }

    /** 세부 유형을 고르지 않았거나 예전 데이터일 때 쓰는 대표 세부 유형 */
    public static DocumentSubtype defaultFor(DocumentType type) {
        return switch (type) {
            case CONTRACT -> CONTRACT;
            case CHANGE_ORDER -> AMENDMENT;
            case SOW -> STATEMENT_OF_WORK;
            case FUNCTIONAL_SPEC -> FUNCTIONAL_SPEC;
            case QUOTATION -> QUOTATION;
            case APPROVAL_EVIDENCE -> APPROVAL_CONFIRMATION;
            case IMPACT_WORKBOOK -> IMPACT_WORKBOOK;
            case OTHER -> REFERENCE;
        };
    }
}
