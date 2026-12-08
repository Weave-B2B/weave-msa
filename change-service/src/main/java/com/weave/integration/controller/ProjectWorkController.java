package com.weave.integration.controller;
import com.weave.global.auth.CurrentMember;
import com.weave.integration.service.ProjectWorkService;
import com.weave.integration.service.JiraQueryService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/integrations/jira/projects/{projectId}/work")
public class ProjectWorkController {
    private final ProjectWorkService work;
    private final JiraQueryService jira;
    @GetMapping public ProjectWorkService.Page list(CurrentMember member, @PathVariable UUID projectId,
            @RequestParam(defaultValue="") String query, @RequestParam(required=false) String cursor) {
        return work.list(member.companyMemberId(), projectId, query, cursor);
    }
    @GetMapping("/{key}") public JiraQueryService.WorkItem detail(CurrentMember member, @PathVariable UUID projectId, @PathVariable String key) {
        return jira.workDetail(member.companyMemberId(), projectId, key);
    }
}
