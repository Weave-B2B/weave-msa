package com.weave.common.ai.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DocumentReviewAiAnalysisSubjectResolverTest {
    private final DocumentReviewProjectGateway gateway = mock(DocumentReviewProjectGateway.class);
    private final DocumentReviewAiAnalysisSubjectResolver resolver = new DocumentReviewAiAnalysisSubjectResolver(gateway);

    @Test void onlyDocumentReviewTypeIsSupported() {
        assertTrue(resolver.supports("DOC_REVIEW")); assertTrue(resolver.supports("doc_review"));
        assertFalse(resolver.supports("SCOPE")); assertFalse(resolver.supports(null));
    }
    @Test void resolvesProjectFromDocumentReview() {
        UUID review = UUID.randomUUID(), project = UUID.randomUUID();
        when(gateway.findProjectId(review)).thenReturn(Optional.of(project));
        assertEquals(project, resolver.resolveProjectId(review));
    }
    @Test void missingDocumentReviewYieldsNullProject() {
        UUID review = UUID.randomUUID(); when(gateway.findProjectId(review)).thenReturn(Optional.empty());
        assertNull(resolver.resolveProjectId(review));
    }
}
