package com.weave.scope.controller;

import com.weave.scope.dto.DocumentJudgmentRef;
import com.weave.scope.facade.ScopeFacade;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/judgments")
@RequiredArgsConstructor
public class InternalDocumentJudgmentController {
    private final ScopeFacade scopeFacade;

    @PostMapping("/document-refs/query")
    public List<DocumentJudgmentRef> documentRefs(@RequestBody Query request) {
        return scopeFacade.getAiJudgmentRefs(request.projectId(), request.documentChunkIds());
    }

    public record Query(UUID projectId, List<UUID> documentChunkIds) {}
}
