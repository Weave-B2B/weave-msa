package com.weave.project.dto;

import com.weave.project.entity.ProjectScheduleItem;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

public final class ProjectScheduleItemDtos {
    private ProjectScheduleItemDtos() {
    }

    public record ScheduleItemRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate
    ) {}

    public record ScheduleItemResponse(UUID scheduleItemId, String name, LocalDate startDate, LocalDate endDate) {
        public static ScheduleItemResponse from(ProjectScheduleItem item) {
            return new ScheduleItemResponse(item.getScheduleItemId(), item.getName(), item.getStartDate(), item.getEndDate());
        }
    }
}
