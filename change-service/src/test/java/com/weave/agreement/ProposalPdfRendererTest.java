package com.weave.agreement;

import static org.assertj.core.api.Assertions.assertThat;

import com.weave.agreement.service.ProposalPdfRenderer;
import com.weave.agreement.service.ProposalPdfRenderer.Document;
import com.weave.agreement.service.ProposalPdfRenderer.Line;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class ProposalPdfRendererTest {
    private final ProposalPdfRenderer renderer = new ProposalPdfRenderer();

    @Test
    void rendersUnifiedQuotationWithReviewedNarrativeAndEscapedText() throws Exception {
        var bytes = renderer.render(example(List.of(
                new Line("텍스트 리뷰 인덱스 이관 및 검색 연동", "BE", "3", "800,000원", "2,400,000원"),
                new Line("검색 품질 비교 및 회귀 시험", "QA", "1", "700,000원", "700,000원"),
                new Line("전환 계획 및 복구 절차 문서화", "BE", "1", "800,000원", "800,000원"))));
        try (var pdf = Loader.loadPDF(bytes)) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(3);
            var text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("변경견적서", "건명: 텍스트 리뷰 인덱스 Pinecone 전환", "4,290,000원",
                    "고객 확인 사항", "원본 리뷰 데이터", "지급 조건", "검증 <A> & 복구");
            assertThat(text).doesNotContain("변경합의서 초안", "##", "<script>");
            assertThat(text.indexOf("변경견적서")).isLessThan(text.indexOf("건명:"));
            var page = new PDFTextStripper();
            page.setStartPage(2); page.setEndPage(2);
            assertThat(page.getText(pdf)).contains("공급가액", "3,900,000원", "390,000원");
            page.setStartPage(3); page.setEndPage(3);
            assertThat(page.getText(pdf)).contains("범위 검토", "산정 가정", "고객 확인 사항");
        }
        String previewDir = System.getProperty("proposal.pdf.previewDir");
        if (previewDir != null) Files.write(Path.of(previewDir, "quote.pdf"), bytes);
    }

    @Test
    void laysOutMultiplePagesWithoutLosingQuoteRowsOrLongNarrative() throws Exception {
        var lines = IntStream.rangeClosed(1, 55)
                .mapToObj(i -> new Line("검색 및 회귀 시험 항목 " + i, "QA", "1", "700,000원", "700,000원"))
                .toList();
        try (var pdf = Loader.loadPDF(renderer.render(example(lines)))) {
            assertThat(pdf.getNumberOfPages()).isGreaterThan(3);
            assertThat(new PDFTextStripper().getText(pdf)).contains("검색 및 회귀 시험 항목 55", "일정 및 협의 조건");
        }
    }

    private Document example(List<Line> lines) {
        String body = """
                # 변경합의서 초안
                ## 변경 요청 및 범위 검토
                텍스트 리뷰 검색용 인덱스를 Pinecone으로 전환하는 요청입니다.
                - 범위 검토: 기존 검색 기능의 저장소 전환이며, 변경 작업에 대한 별도 견적입니다.
                - 참조 근거: CTR-TB-001 및 기능명세서의 텍스트 리뷰 검색 항목을 기준으로 검토했습니다.
                ## 산정 가정 및 제외 사항
                - 텍스트 리뷰 인덱스만 전환합니다. 이미지·영상 검색과 추천 모델 변경은 제외합니다.
                - 원본 리뷰 데이터와 기존 임베딩을 재사용하며, 신규 데이터 정제는 포함하지 않습니다.
                - Pinecone 이용료 및 외부 서비스 사용료는 본 개발 견적에 포함하지 않습니다.
                - 검증 <A> & 복구 절차를 점검한 후 전환합니다.
                ## 고객 확인 사항
                - 원본 리뷰 데이터 접근 권한과 Pinecone 대상 환경을 제공해 주세요.
                - 검색 품질 비교 기준과 전환 가능 시간을 확인해 주세요.
                ## 추가 협의 사항
                적용일: 고객 확인 후 협의
                검수 기준: 대표 질의의 검색 결과 비교 및 회귀 시험 결과 확인
                지급 조건: 발주 확인 시 별도 협의
                """;
        return new Document(true, "텍스트 리뷰 인덱스 Pinecone 전환", "QUO-CR-62-r1-v2",
                "CR-62", "서울 여행 AI 챗봇, TripBranch", "관광공사 (예시)", "고객사 담당자",
                "2026-12-14", "2026-12-31", "CTR-TB-001-v2.0", "인력·선행 작업 확인 후 확정",
                "협의 필요", "8시간", "5", "3,900,000원", null, null, null,
                "3,900,000원", "390,000원", "4,290,000원", lines, body);
    }
}
