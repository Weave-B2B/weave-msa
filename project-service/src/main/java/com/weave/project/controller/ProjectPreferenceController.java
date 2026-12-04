package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.service.ProjectPreferenceService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}")
public class ProjectPreferenceController {
    private final ProjectPreferenceService preferences;
    @PutMapping("/favorite")
    public ResponseEntity<Void> favorite(@PathVariable UUID projectId, CurrentMember actor) {
        preferences.favorite(projectId, actor, true);
        return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/favorite")
    public ResponseEntity<Void> unfavorite(@PathVariable UUID projectId, CurrentMember actor) {
        preferences.favorite(projectId, actor, false);
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/views")
    public ResponseEntity<Void> viewed(@PathVariable UUID projectId, CurrentMember actor) {
        preferences.viewed(projectId, actor);
        return ResponseEntity.noContent().build();
    }
}
