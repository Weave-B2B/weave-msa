package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.ProjectScheduleItemDtos.ScheduleItemRequest;
import com.weave.project.dto.ProjectScheduleItemDtos.ScheduleItemResponse;
import com.weave.project.service.ProjectScheduleItemService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}/schedule-items")
public class ProjectScheduleItemController {
    private final ProjectScheduleItemService schedules;

    @GetMapping
    public List<ScheduleItemResponse> list(@PathVariable UUID projectId, CurrentMember actor) {
        return schedules.list(projectId, actor);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ScheduleItemResponse create(@PathVariable UUID projectId, CurrentMember actor,
                                       @Valid @RequestBody ScheduleItemRequest request) {
        return schedules.create(projectId, actor, request);
    }

    @PutMapping("/{scheduleItemId}")
    public ScheduleItemResponse update(@PathVariable UUID projectId, @PathVariable UUID scheduleItemId, CurrentMember actor,
                                       @Valid @RequestBody ScheduleItemRequest request) {
        return schedules.update(projectId, scheduleItemId, actor, request);
    }

    @DeleteMapping("/{scheduleItemId}")
    public ResponseEntity<Void> delete(@PathVariable UUID projectId, @PathVariable UUID scheduleItemId, CurrentMember actor) {
        schedules.delete(projectId, scheduleItemId, actor);
        return ResponseEntity.noContent().build();
    }
}
