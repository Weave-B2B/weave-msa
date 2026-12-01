package com.weave.project.internal;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.weave.project.entity.DocumentReview;
import com.weave.project.repository.DocumentReviewRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentReviewProjectInternalControllerTest {
    private final DocumentReviewRepository repository = mock(DocumentReviewRepository.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new DocumentReviewInternalController(repository)).build();

    @Test
    void returnsProjectIdWhenReviewExists() throws Exception {
        UUID reviewId = UUID.randomUUID(), projectId = UUID.randomUUID();
        DocumentReview review = mock(DocumentReview.class);
        when(review.getProjectId()).thenReturn(projectId);
        when(repository.findById(reviewId)).thenReturn(Optional.of(review));
        mvc.perform(get("/internal/v1/document-reviews/{id}/project", reviewId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.projectId").value(projectId.toString()));
    }

    @Test
    void returnsNoContentWhenReviewDoesNotExist() throws Exception {
        UUID reviewId = UUID.randomUUID();
        when(repository.findById(reviewId)).thenReturn(Optional.empty());
        mvc.perform(get("/internal/v1/document-reviews/{id}/project", reviewId))
                .andExpect(status().isNoContent());
    }
}
