package com.weave.project.entity;

import com.weave.global.util.BusinessTime;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 작업 일정 달력에 PM이 직접 등록하는 일정 */
@Entity
@Table(name = "project_schedule_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectScheduleItem {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "schedule_item_id", nullable = false)
    private UUID scheduleItemId;
    @Column(name = "project_id", nullable = false)
    private UUID projectId;
    @Column(name = "name", nullable = false, length = 100)
    private String name;
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;
    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static ProjectScheduleItem create(UUID projectId, String name, LocalDate startDate, LocalDate endDate, UUID createdBy) {
        ProjectScheduleItem item = new ProjectScheduleItem();
        item.projectId = projectId;
        item.createdBy = createdBy;
        item.createdAt = BusinessTime.now();
        item.change(name, startDate, endDate);
        return item;
    }

    public void change(String name, LocalDate startDate, LocalDate endDate) {
        this.name = name;
        this.startDate = startDate;
        this.endDate = endDate;
        this.updatedAt = BusinessTime.now();
    }
}
