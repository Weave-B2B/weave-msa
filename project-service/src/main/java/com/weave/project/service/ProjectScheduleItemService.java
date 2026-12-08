package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.ProjectScheduleItemDtos.ScheduleItemRequest;
import com.weave.project.dto.ProjectScheduleItemDtos.ScheduleItemResponse;
import com.weave.project.entity.ProjectScheduleItem;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.ProjectScheduleItemRepository;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 작업 일정 달력의 직접 등록 일정. 조회는 프로젝트 멤버, 등록·수정·삭제는 프로젝트 PM */
@Service @RequiredArgsConstructor
public class ProjectScheduleItemService {
    static final int MAX_ITEMS = 500;
    static final long MAX_PERIOD_DAYS = 1100;

    private final ProjectScheduleItemRepository items;
    private final ProjectAccessChecker access;

    @Transactional(readOnly = true)
    public List<ScheduleItemResponse> list(UUID projectId, CurrentMember actor) {
        access.getProjectAsMember(projectId, actor);
        return items.findByProjectIdOrderByStartDateAscEndDateAscCreatedAtAsc(projectId).stream()
                .map(ScheduleItemResponse::from).toList();
    }

    @Transactional
    public ScheduleItemResponse create(UUID projectId, CurrentMember actor, ScheduleItemRequest request) {
        // 프로젝트를 잠가 개수 제한을 동시에 넘지 않게 한다
        access.getProjectAsPmForUpdate(projectId, actor);
        validate(request);
        if (items.countByProjectId(projectId) >= MAX_ITEMS) {
            throw new BusinessException(ProjectErrorCode.SCHEDULE_ITEM_LIMIT_EXCEEDED);
        }
        ProjectScheduleItem item = ProjectScheduleItem.create(projectId, request.name().strip(),
                request.startDate(), request.endDate(), actor.companyMemberId());
        return ScheduleItemResponse.from(items.save(item));
    }

    @Transactional
    public ScheduleItemResponse update(UUID projectId, UUID scheduleItemId, CurrentMember actor, ScheduleItemRequest request) {
        access.getProjectAsPm(projectId, actor);
        validate(request);
        ProjectScheduleItem item = find(projectId, scheduleItemId);
        item.change(request.name().strip(), request.startDate(), request.endDate());
        return ScheduleItemResponse.from(item);
    }

    @Transactional
    public void delete(UUID projectId, UUID scheduleItemId, CurrentMember actor) {
        access.getProjectAsPm(projectId, actor);
        items.delete(find(projectId, scheduleItemId));
    }

    private ProjectScheduleItem find(UUID projectId, UUID scheduleItemId) {
        return items.findByScheduleItemIdAndProjectId(scheduleItemId, projectId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.SCHEDULE_ITEM_NOT_FOUND));
    }

    private static void validate(ScheduleItemRequest request) {
        if (request.endDate().isBefore(request.startDate())
                || ChronoUnit.DAYS.between(request.startDate(), request.endDate()) > MAX_PERIOD_DAYS) {
            throw new BusinessException(ProjectErrorCode.SCHEDULE_ITEM_PERIOD_INVALID);
        }
    }
}
