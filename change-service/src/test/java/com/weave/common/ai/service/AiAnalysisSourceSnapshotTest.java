package com.weave.common.ai.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.SourceAnalysisReference;
import com.weave.common.ai.dispatch.AiAnalysisRequestedEvent;
import com.weave.common.ai.entity.AiAnalysis;
import com.weave.common.ai.repository.AiAnalysisRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class AiAnalysisSourceSnapshotTest {
    @Test void sourceMetadataIsStoredButNeverSentToAi() throws Exception {
        var repo=mock(AiAnalysisRepository.class); var events=mock(ApplicationEventPublisher.class);
        when(repo.save(any())).thenAnswer(i->i.getArgument(0));
        var mapper=new ObjectMapper();
        var service=new AiAnalysisService(repo,Clock.systemUTC(),mapper,List.of(),events);
        var payload=mapper.createObjectNode().put("message_text","처음 원문");
        var ref=new SourceAnalysisReference(UUID.randomUUID(),"a".repeat(64));
        service.request(UUID.randomUUID(),UUID.randomUUID(),"DECOMPOSITION",payload,true,ref);
        var captured=ArgumentCaptor.forClass(AiAnalysis.class);verify(repo).save(captured.capture());
        var snapshot=mapper.readTree(captured.getValue().getInputSnapshot());
        assertThat(snapshot.path("source_ref").path("request_source_id").asText()).isEqualTo(ref.requestSourceId().toString());
        assertThat(snapshot.path("source_ref").path("content_hash").asText()).isEqualTo(ref.contentHash());
        var event=ArgumentCaptor.forClass(AiAnalysisRequestedEvent.class);verify(events).publishEvent(event.capture());
        assertThat(event.getValue().input()).isEqualTo(payload);
        assertThat(payload.has("source_ref")).isFalse();
    }
}
