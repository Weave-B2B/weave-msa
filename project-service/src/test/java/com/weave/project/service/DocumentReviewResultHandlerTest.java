package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.project.entity.DocumentReview;
import com.weave.project.entity.DocumentReviewFinding;
import com.weave.project.entity.enums.DocumentReviewStatus;
import com.weave.project.repository.DocumentReviewFindingRepository;
import com.weave.project.repository.DocumentReviewRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DocumentReviewResultHandlerTest {

    private final DocumentReviewRepository reviewRepository = mock(DocumentReviewRepository.class);
    private final DocumentReviewFindingRepository findingRepository = mock(DocumentReviewFindingRepository.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-27T03:00:00Z"), ZoneOffset.UTC);
    private final DocumentReviewResultHandler handler =
            new DocumentReviewResultHandler(reviewRepository, findingRepository, objectMapper, clock);
    private final UUID versionId = UUID.randomUUID();
    private DocumentReview review;

    @BeforeEach
    void setUp() {
        review = DocumentReview.queued(UUID.randomUUID(), "k", "[{\"documentVersionId\":\"" + versionId + "\"}]",
                LocalDate.of(2026, 11, 1), 3, UUID.randomUUID(), OffsetDateTime.now(clock));
        when(reviewRepository.findById(review.getDocumentReviewId())).thenReturn(Optional.of(review));
    }

    private String key(String item) {
        return versionId + "@v1#" + item;
    }

    @Test @DisplayName("결과를 후보로 저장하고 검토를 완료한다")
    @SuppressWarnings("unchecked")
    void savesFindingsAndCompletesReview() throws Exception {
        String output = """
                {"findings":[
                  {"type":"CHANGE","items":["%s"],"title":"검수 기간 변경","explanation":"7일→14일","confidence":"high","change":"modified"},
                  {"type":"UNCHECKED","items":[],"title":"추출 실패 문서","source":"system"}],
                 "unchecked":[{"document_id":"x"}],"coverage":{"checked":10,"total":10}}
                """.formatted(key("i1"));

        handler.onCompleted(UUID.randomUUID(), review.getDocumentReviewId(), objectMapper.readTree(output));

        ArgumentCaptor<List<DocumentReviewFinding>> rows = ArgumentCaptor.forClass(List.class);
        verify(findingRepository).saveAll(rows.capture());
        assertThat(rows.getValue()).extracting(DocumentReviewFinding::getFindingType).containsExactly("CHANGE", "UNCHECKED");
        assertThat(rows.getValue()).extracting(DocumentReviewFinding::getFindingNo).containsExactly(1, 2);
        assertThat(rows.getValue().get(1).getFindingSource()).isEqualTo("system");
        assertThat(review.getReviewStatus()).isEqualTo(DocumentReviewStatus.COMPLETED);
        assertThat(review.getCoverage()).contains("\"checked\":10");
    }

    @Test @DisplayName("대상이 아닌 항목 키와 모르는 종류를 거부한다")
    void rejectsUnknownFindingItemsAndTypes() throws Exception {
        String otherKey = UUID.randomUUID() + "@v1#i1";
        assertThatThrownBy(() -> handler.onCompleted(UUID.randomUUID(), review.getDocumentReviewId(), objectMapper.readTree(
                "{\"findings\":[{\"type\":\"CHANGE\",\"items\":[\"" + otherKey + "\"],\"title\":\"t\"}]}")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> handler.onCompleted(UUID.randomUUID(), review.getDocumentReviewId(), objectMapper.readTree(
                "{\"findings\":[{\"type\":\"GUESS\",\"items\":[\"" + key("i1") + "\"],\"title\":\"t\"}]}")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> handler.onCompleted(UUID.randomUUID(), review.getDocumentReviewId(), objectMapper.readTree(
                "{\"findings\":[{\"type\":\"MISSING\",\"items\":[],\"title\":\"t\"}]}")))
                .isInstanceOf(BusinessException.class);
        verify(findingRepository, never()).saveAll(anyList());
        assertThat(review.getReviewStatus()).isEqualTo(DocumentReviewStatus.QUEUED);
    }

    @Test @DisplayName("같은 결과가 다시 오면 저장하지 않는다")
    void ignoresDuplicateResult() throws Exception {
        when(findingRepository.existsByDocumentReviewId(review.getDocumentReviewId())).thenReturn(true);
        handler.onCompleted(UUID.randomUUID(), review.getDocumentReviewId(), objectMapper.readTree("{\"findings\":[]}"));
        verify(findingRepository, never()).saveAll(anyList());
    }

    @Test @DisplayName("실패하면 검토를 실패로 남긴다")
    void recordsFailure() {
        UUID analysisId = UUID.randomUUID();
        when(reviewRepository.findByAiAnalysisId(analysisId)).thenReturn(Optional.of(review));
        handler.onFailed(analysisId, "OUTPUT_INVALID", false);
        assertThat(review.getReviewStatus()).isEqualTo(DocumentReviewStatus.FAILED);
        assertThat(review.getErrorCode()).isEqualTo("OUTPUT_INVALID");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 같은_조합을_다시_검토하면_같은_근거의_담당자_확인을_이어_붙인다() throws Exception {
        DocumentReview prev = DocumentReview.queued(review.getProjectId(), "k", review.getTargets(), LocalDate.of(2026, 11, 1), 3,
                UUID.randomUUID(), OffsetDateTime.now(clock));
        org.springframework.test.util.ReflectionTestUtils.setField(prev, "reviewStatus", DocumentReviewStatus.COMPLETED);
        DocumentReviewFinding handled = DocumentReviewFinding.of(prev.getDocumentReviewId(), 1, "CHANGE", "agent", "modified", "기간",
                null, "high", "[\"" + key("i1") + "\"]");
        UUID pm = UUID.randomUUID();
        handled.handle(com.weave.project.entity.enums.FindingHandlingStatus.CONFIRMED, "확인함", pm, OffsetDateTime.now(clock));
        when(reviewRepository.findByProjectIdAndTargetKeyOrderByRequestedAtDesc(review.getProjectId(), "k")).thenReturn(List.of(review, prev));
        when(findingRepository.findByDocumentReviewIdOrderByFindingNoAsc(prev.getDocumentReviewId())).thenReturn(List.of(handled));
        String output = """
                {"findings":[
                  {"type":"CHANGE","items":["%s"],"title":"계약 기간이 바뀜","change":"modified"},
                  {"type":"CHANGE","items":["%s"],"title":"다른 항목","change":"modified"}],
                 "unchecked":[],"coverage":{}}
                """.formatted(key("i1"), key("i2"));

        handler.onCompleted(UUID.randomUUID(), review.getDocumentReviewId(), objectMapper.readTree(output));

        ArgumentCaptor<List<DocumentReviewFinding>> rows = ArgumentCaptor.forClass(List.class);
        verify(findingRepository).saveAll(rows.capture());
        assertThat(rows.getValue().get(0).getHandlingStatus()).isEqualTo(com.weave.project.entity.enums.FindingHandlingStatus.CONFIRMED);
        assertThat(rows.getValue().get(0).getHandlingNote()).isEqualTo("이전 검토에서 이어 옴 · 확인함");
        assertThat(rows.getValue().get(0).getHandledBy()).isEqualTo(pm);
        assertThat(rows.getValue().get(1).getHandlingStatus()).isEqualTo(com.weave.project.entity.enums.FindingHandlingStatus.UNREVIEWED);
    }
}
