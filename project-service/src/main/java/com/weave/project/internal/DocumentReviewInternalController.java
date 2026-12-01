package com.weave.project.internal;

import com.weave.project.repository.DocumentReviewRepository;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/document-reviews")
@RequiredArgsConstructor
public class DocumentReviewInternalController {
    private final DocumentReviewRepository repository;
    @GetMapping("/{reviewId}/project")
    public ResponseEntity<Map<String, UUID>> project(@PathVariable UUID reviewId) {
        return repository.findById(reviewId).map(r -> ResponseEntity.ok(Map.of("projectId", r.getProjectId())))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NO_CONTENT).build());
    }
}
