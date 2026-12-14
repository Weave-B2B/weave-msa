package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.RunResult;
import com.weave.run.repository.RunResultRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 총괄 항목 ID → 검토 버전 요청 항목 ID 대응 (Agent 3 견적 동기화용) */
class RunReviewItemSyncTest {
    final ObjectMapper mapper = new ObjectMapper();
    final RunResultRepository results = mock(RunResultRepository.class);
    final ChangeRequestFacade changeRequests = mock(ChangeRequestFacade.class);
    final RunCoordinationService service = new RunCoordinationService(null, results, null, null, null, null,
            changeRequests, null, null, null, mapper, Clock.systemUTC(), mock(RunContinuationStore.class));

    @Test
    void mapsOrchestrationItemIdsToReviewItemsByTypeAndContent() throws Exception {
        var run = spy(AnalysisRun.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.now()));
        var agent = mock(com.weave.run.entity.AnalysisRunAgent.class);
        when(agent.getCurrentResultId()).thenReturn("a1-result");
        doReturn(agent).when(run).agent(com.weave.run.entity.AgentType.AGENT1);
        var a1 = mock(RunResult.class);
        when(a1.getResultPayload()).thenReturn("""
                {"items":[{"item_id":"CR-1","item_type":"function","text":" 추천 조건 변경 "},
                          {"item_id":"CR-2","item_type":"question","text":"견적 요청"}]}""");
        when(results.findByRunIdAndResultId(run.getRunId(), "a1-result")).thenReturn(Optional.of(a1));
        UUID review = UUID.randomUUID(), estimateItem = UUID.randomUUID(), changeItem = UUID.randomUUID();
        // 조회 순서가 저장 순서와 달라도 유형·내용으로 짝짓는다
        var reviewItems = List.of(item(estimateItem, "견적 요청", "question"), item(changeItem, "추천 조건 변경", "function"));
        when(changeRequests.getReviewItems(review)).thenReturn(new ReviewItemsResponse(review, null, null, null, List.of(), reviewItems));

        JsonNode out = service.withReviewItemIds(run, review, mapper.readTree("""
                {"estimates":[{"item_ids":["CR-1"],"lines":[{"item_ids":["CR-1","UNKNOWN"]}]}]}"""));

        assertThat(out.at("/estimates/0/item_ids/0").asText()).isEqualTo(changeItem.toString());
        assertThat(out.at("/estimates/0/lines/0/item_ids/0").asText()).isEqualTo(changeItem.toString());
        assertThat(out.at("/estimates/0/lines/0/item_ids/1").asText()).isEqualTo("UNKNOWN");
    }

    @Test
    void mapsEachReviewItemOnlyOnceAndLeavesUnmatchedItemsOut() throws Exception {
        var run = spy(AnalysisRun.create(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.now()));
        var agent = mock(com.weave.run.entity.AnalysisRunAgent.class);
        when(agent.getCurrentResultId()).thenReturn("a1-result");
        doReturn(agent).when(run).agent(com.weave.run.entity.AgentType.AGENT1);
        var a1 = mock(RunResult.class);
        // 같은 문장의 항목 2개 + 검토 버전에 없는 항목 1개
        when(a1.getResultPayload()).thenReturn("""
                {"items":[{"item_id":"CR-1","item_type":"function","text":"쿠폰 조건 변경"},
                          {"item_id":"CR-2","item_type":"function","text":"쿠폰 조건 변경"},
                          {"item_id":"CR-3","item_type":"function","text":"검토 버전에 없는 항목"}]}""");
        when(results.findByRunIdAndResultId(run.getRunId(), "a1-result")).thenReturn(Optional.of(a1));
        UUID review = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        var reviewItems = List.of(item(first, "쿠폰 조건 변경", "function"), item(second, "쿠폰 조건 변경", "function"));
        when(changeRequests.getReviewItems(review)).thenReturn(new ReviewItemsResponse(review, null, null, null, List.of(), reviewItems));

        var ids = service.runItemToReviewItemIds(run, review);

        // 한 요청 항목이 두 총괄 항목에 연결되지 않는다
        assertThat(ids).containsEntry("CR-1", first.toString()).containsEntry("CR-2", second.toString());
        assertThat(ids).doesNotContainKey("CR-3");
    }

    private static ReviewItemsResponse.Item item(UUID id, String content, String type) {
        var item = mock(ReviewItemsResponse.Item.class);
        when(item.requestItemId()).thenReturn(id);
        when(item.content()).thenReturn(content);
        when(item.itemType()).thenReturn(type);
        return item;
    }
}
