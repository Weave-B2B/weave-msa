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
    void rendersKoreanQuoteAndNegotiationDraftWithEscapedText() throws Exception {
        for (boolean agreement : List.of(false, true)) {
            var bytes = renderer.render(example(agreement, List.of(
                    new Line("Pinecone 전환 및 검증 <A> & 복구", "BE", "3", "800,000원", "2,400,000원"))));
            try (var pdf = Loader.loadPDF(bytes)) {
                assertThat(pdf.getNumberOfPages()).isEqualTo(3);
                var text = new PDFTextStripper().getText(pdf);
                assertThat(text).contains("취향 검색 이관", "Pinecone 전환 및 검증 <A> & 복구", "4,290,000원");
                assertThat(text).contains(agreement ? "효력일 및 서명" : "검토 초안");
            }
            String previewDir = System.getProperty("proposal.pdf.previewDir");
            if (previewDir != null) Files.write(Path.of(previewDir, agreement ? "agreement.pdf" : "quote.pdf"), bytes);
        }
    }

    @Test
    void laysOutMultiplePagesWithoutLosingQuoteRows() throws Exception {
        var lines = IntStream.rangeClosed(1, 55)
                .mapToObj(i -> new Line("검색 및 회귀 시험 항목 " + i, "QA", "1", "700,000원", "700,000원"))
                .toList();
        try (var pdf = Loader.loadPDF(renderer.render(example(false, lines)))) {
            assertThat(pdf.getNumberOfPages()).isGreaterThan(3);
            assertThat(new PDFTextStripper().getText(pdf)).contains("검색 및 회귀 시험 항목 55", "일정 가정과 검토 조건");
        }
    }

    private Document example(boolean agreement, List<Line> lines) {
        return new Document(agreement, false,
                "TripBranch 취향 검색 이관 " + (agreement ? "변경협의서 초안" : "견적서"),
                agreement ? "CO-DRAFT-CR-TB-001-r1-v1" : "QUO-CR-TB-001-r1-v1",
                "CR-TB-001", "TripBranch 여행 추천 서비스", "예시 고객사", "고객사 담당자",
                "2026-10-12", "2026-10-26", "CTR-TB-001-v1.0", "기술 전환 2026-10-19 목표",
                "2026-12-31", "8시간", "5", "3,900,000원", null, null, null, "3,900,000원", "390,000원", "4,290,000원", lines);
    }
}

