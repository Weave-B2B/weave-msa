package com.weave.changerequest.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** G-17 소유권 조회를 B Facade로 위임한다. */
class ChangeRequestAiAnalysisSubjectResolverTest {

    private final ChangeRequestFacade changeRequestFacade = mock(ChangeRequestFacade.class);
    private final ChangeRequestAiAnalysisSubjectResolver resolver =
            new ChangeRequestAiAnalysisSubjectResolver(changeRequestFacade);

    @Test
    void reviewVersionSubjectTypesAreOwnedByChangeRequest() {
        assertTrue(resolver.supports("SCOPE"));
        assertTrue(resolver.supports("decomposition"));
        assertTrue(resolver.supports("IMPACT"));
        assertTrue(resolver.supports("PROPOSAL_DRAFT"));
        assertFalse(resolver.supports("DOC_REVIEW"));
        assertFalse(resolver.supports(null));
    }

    @Test
    void resolvesProjectFromReviewContext() {
        UUID reviewVersionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(changeRequestFacade.getReviewContext(reviewVersionId))
                .thenReturn(new ReviewContext(reviewVersionId, projectId, UUID.randomUUID()));

        assertEquals(projectId, resolver.resolveProjectId(reviewVersionId));
    }

    @Test
    void missingReviewVersionYieldsNullProject() {
        UUID reviewVersionId = UUID.randomUUID();
        when(changeRequestFacade.getReviewContext(reviewVersionId))
                .thenThrow(new BusinessException(GlobalErrorCode.NOT_FOUND));

        assertNull(resolver.resolveProjectId(reviewVersionId));
    }
}
