package com.weave.scope;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.ScopeAnalysisInput;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.integration.ScopeProjectGateway.ChunkView;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.repository.ItemEvidenceRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

/**
 * AI 결과 처리 통합 테스트: 실제 G AiAnalysisFacade(요청 → complete)가 C 결과 처리기를 부르고,
 * G 결과 저장과 C 근거 저장이 함께 되는지 로컬 Postgres로 확인한다. B·A·E는 Mock (AI 서버 없이).
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@SpringBootTest(classes = ChangeServiceApplication.class)
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ScopeAnalysisResultIntegrationTest {

    @Autowired
    private AiAnalysisFacade aiAnalysisFacade;

    @Autowired
    private ItemEvidenceRepository itemEvidenceRepository;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;

    @MockitoBean
    private ScopeProjectGateway scopeProjectGateway;

    @MockitoBean
    private AgreementFacade agreementFacade;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID baselineId = UUID.randomUUID();
    private final UUID documentVersionId = UUID.randomUUID();
    private final UUID chunkId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        UUID projectId = UUID.randomUUID();
        when(changeRequestFacade.getReviewContext(reviewVersionId)).thenReturn(new ReviewContext(reviewVersionId, projectId, baselineId, null));
        when(changeRequestFacade.getReviewItemHistory(reviewVersionId)).thenReturn(new ReviewItemsResponse(reviewVersionId,
                UUID.randomUUID(), projectId, baselineId, List.of(),
                List.of(new ReviewItemsResponse.Item(itemId, UUID.randomUUID(), "항목", "function", null, null, null, "AI"))));
        when(scopeProjectGateway.findChunk(documentVersionId, "F-07", 3)).thenReturn(Optional.of(chunkId));
        when(scopeProjectGateway.getChunks(anyList())).thenReturn(Map.of(chunkId, new ChunkView(chunkId,
                "간편결제(카카오페이 등)는 최초 범위에서 제외한다.", 3, "F-07", 0, 28, documentVersionId, 1, UUID.randomUUID(),
                "기능명세서", "FUNCTIONAL_SPEC", Set.of(baselineId))));
    }

    @Test
    @DisplayName("G complete → C 처리기가 AI 근거를 저장하고, G는 분석을 COMPLETED로 결과와 함께 저장한다")
    void completeSavesEvidencesAndResult() {
        UUID analysisId = request();

        aiAnalysisFacade.complete(analysisId, output("out_of_scope", true));
        entityManager.flush();
        entityManager.clear();

        List<ItemEvidence> evidences = itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(analysisId);
        assertThat(evidences).hasSize(1);
        assertThat(evidences.get(0).getRequestItemId()).isEqualTo(itemId);
        assertThat(evidences.get(0).getDocumentChunkId()).isEqualTo(chunkId);
        assertThat(evidences.get(0).getLocationVerified()).isTrue();
        assertThat(aiAnalysisFacade.getAnalysis(analysisId).analysisStatus()).isEqualTo("COMPLETED");
        assertThat(aiAnalysisFacade.getAnalysis(analysisId).result().path("assessments").get(0).path("label").asText())
                .isEqualTo("out_of_scope");
    }

    @Test
    @DisplayName("C가 결과를 거부하면(근거 없는 out_of_scope) 예외가 나고 근거·결과 모두 저장되지 않는다")
    void rejectedResultSavesNothing() {
        UUID analysisId = request();

        assertThatThrownBy(() -> aiAnalysisFacade.complete(analysisId, output("out_of_scope", false)))
                .isInstanceOf(BusinessException.class);

        assertThat(itemEvidenceRepository.existsByAiAnalysisId(analysisId)).isFalse();
        assertThat(aiAnalysisFacade.getAnalysis(analysisId).analysisStatus()).isEqualTo("QUEUED");
        assertThat(aiAnalysisFacade.getAnalysis(analysisId).result()).isNull();
    }

    private UUID request() {
        ObjectNode input = objectMapper.createObjectNode();
        input.putArray("items").addObject().put("item_id", itemId.toString());
        AiJobView job = aiAnalysisFacade.requestScopeAnalysis(reviewVersionId, actorId, new ScopeAnalysisInput(input));
        entityManager.flush();
        return job.aiAnalysisId();
    }

    private ObjectNode output(String label, boolean withEvidence) {
        ObjectNode output = objectMapper.createObjectNode();
        output.putObject("meta").put("schema_version", "0.3.0");
        output.put("status", "READY_FOR_REVIEW");
        output.putArray("questions");
        ObjectNode assessment = output.putArray("assessments").addObject();
        assessment.put("item_id", itemId.toString());
        assessment.put("label", label);
        if (withEvidence) {
            ObjectNode evidence = assessment.putArray("evidence").addObject();
            evidence.put("doc_version", documentVersionId.toString());
            evidence.put("section_id", "F-07");
            evidence.put("page", 3);
            evidence.put("quote", "간편결제(카카오페이 등)는 최초 범위에서 제외한다.");
        } else {
            assessment.putArray("evidence");
        }
        return output;
    }
}
