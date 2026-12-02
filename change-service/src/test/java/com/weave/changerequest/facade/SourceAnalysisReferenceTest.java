package com.weave.changerequest.facade;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.weave.changerequest.dto.SourceAnalysisReference;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.RequestSourceRepository;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class SourceAnalysisReferenceTest {
    @Mock RequestSourceRepository repository;
    @InjectMocks ChangeRequestFacade facade;
    private final UUID crId = UUID.randomUUID(), id = UUID.randomUUID();
    private final OffsetDateTime when = OffsetDateTime.parse("2026-11-25T00:00:00Z");

    private RequestSource source(String text, UUID sourceId) {
        ChangeRequest cr = mock(ChangeRequest.class);
        lenient().when(cr.getChangeRequestId()).thenReturn(crId);
        var source = RequestSource.create(cr, text,"고객",null,"EMAIL",when,"a".repeat(64),when,UUID.randomUUID());
        ReflectionTestUtils.setField(source,"requestSourceId",sourceId);
        return source;
    }
    @Test void pinsOriginalEvenWhenANewReplyArrives() {
        var original=source("원문",id);var reply=source("새 회신",UUID.randomUUID());
        when(repository.findAllByChangeRequestId(crId)).thenReturn(List.of(original,reply));
        assertThat(facade.pinAnalysisSource(crId,"원문",when.toString()))
                .isEqualTo(new SourceAnalysisReference(id,"a".repeat(64)));
    }
    @Test void ambiguousLegacyTextIsRejected() {
        var first=source("확인",id); var second=source("확인",UUID.randomUUID());
        when(repository.findAllByChangeRequestId(crId)).thenReturn(List.of(first,second));
        assertThatThrownBy(()->facade.pinAnalysisSource(crId,"확인",null)).hasMessageContaining("하나로 확인");
    }
    @Test void wrongHashOrOwnerDoesNotOverwrite() {
        var original=source("원문",id);when(repository.findById(id)).thenReturn(Optional.of(original));
        assertThatThrownBy(()->facade.updateSourceAnalysis(crId,new SourceAnalysisReference(id,"b".repeat(64)),"요약","제목"))
                .hasMessageContaining("일치하지");
        assertThatThrownBy(()->facade.updateSourceAnalysis(UUID.randomUUID(),new SourceAnalysisReference(id,"a".repeat(64)),"요약","제목"))
                .hasMessageContaining("일치하지");
        assertThat(original.getTitle()).isNull();assertThat(original.getSummary()).isNull();
    }
    @Test void sameDomainRulesPreserveBlanksAndLimitTitleLength() {
        var original=source("원문",id);when(repository.findById(id)).thenReturn(Optional.of(original));
        var ref=new SourceAnalysisReference(id,"a".repeat(64));
        facade.updateSourceAnalysis(crId,ref,"원문 요약","가".repeat(25));
        facade.updateSourceAnalysis(crId,ref," ",null);
        assertThat(original.getTitle()).hasSize(20);assertThat(original.getSummary()).isEqualTo("원문 요약");
    }
}
