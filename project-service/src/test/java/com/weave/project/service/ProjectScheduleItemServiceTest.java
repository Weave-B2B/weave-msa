package com.weave.project.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.dto.ProjectScheduleItemDtos.ScheduleItemRequest;
import com.weave.project.entity.ProjectScheduleItem;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.ProjectScheduleItemRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProjectScheduleItemServiceTest {
    private final ProjectScheduleItemRepository items = mock(ProjectScheduleItemRepository.class);
    private final ProjectAccessChecker access = mock(ProjectAccessChecker.class);
    private final ProjectScheduleItemService service = new ProjectScheduleItemService(items, access);
    private final UUID projectId = UUID.randomUUID();
    private final CurrentMember actor = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
    private final LocalDate start = LocalDate.of(2026, 12, 1);

    private ScheduleItemRequest request(String name, LocalDate from, LocalDate to) {
        return new ScheduleItemRequest(name, from, to);
    }

    @Test void membersReadScheduleItemsInStartOrder() {
        var item = ProjectScheduleItem.create(projectId, "설계", start, start.plusDays(4), actor.companyMemberId());
        when(items.findByProjectIdOrderByStartDateAscEndDateAscCreatedAtAsc(projectId)).thenReturn(List.of(item));
        var result = service.list(projectId, actor);
        verify(access).getProjectAsMember(projectId, actor);
        assertEquals("설계", result.get(0).name());
        assertEquals(start.plusDays(4), result.get(0).endDate());
    }

    @Test void pmCreatesTrimmedItemUnderProjectLock() {
        when(items.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var result = service.create(projectId, actor, request("  개발  ", start, start));
        verify(access).getProjectAsPmForUpdate(projectId, actor);
        assertEquals("개발", result.name());
        assertEquals(start, result.startDate());
    }

    @Test void nonPmCannotChangeSchedule() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(access).getProjectAsPmForUpdate(projectId, actor);
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(access).getProjectAsPm(projectId, actor);
        UUID itemId = UUID.randomUUID();
        assertThrows(BusinessException.class, () -> service.create(projectId, actor, request("개발", start, start)));
        assertThrows(BusinessException.class, () -> service.update(projectId, itemId, actor, request("개발", start, start)));
        assertThrows(BusinessException.class, () -> service.delete(projectId, itemId, actor));
        verify(items, never()).save(any());
        verify(items, never()).delete(any());
    }

    @Test void rejectsReversedOrTooLongPeriodAndLimit() {
        var reversed = assertThrows(BusinessException.class, () -> service.create(projectId, actor, request("개발", start, start.minusDays(1))));
        assertEquals(ProjectErrorCode.SCHEDULE_ITEM_PERIOD_INVALID, reversed.getErrorCode());
        assertThrows(BusinessException.class, () -> service.create(projectId, actor, request("개발", start, start.plusDays(1101))));
        when(items.countByProjectId(projectId)).thenReturn((long) ProjectScheduleItemService.MAX_ITEMS);
        var limit = assertThrows(BusinessException.class, () -> service.create(projectId, actor, request("개발", start, start)));
        assertEquals(ProjectErrorCode.SCHEDULE_ITEM_LIMIT_EXCEEDED, limit.getErrorCode());
        verify(items, never()).save(any());
    }

    @Test void updateAndDeleteOnlyTouchItemsOfThisProject() {
        UUID itemId = UUID.randomUUID();
        when(items.findByScheduleItemIdAndProjectId(itemId, projectId)).thenReturn(Optional.empty());
        var missing = assertThrows(BusinessException.class, () -> service.update(projectId, itemId, actor, request("개발", start, start)));
        assertEquals(ProjectErrorCode.SCHEDULE_ITEM_NOT_FOUND, missing.getErrorCode());
        assertThrows(BusinessException.class, () -> service.delete(projectId, itemId, actor));

        var item = ProjectScheduleItem.create(projectId, "설계", start, start, actor.companyMemberId());
        when(items.findByScheduleItemIdAndProjectId(itemId, projectId)).thenReturn(Optional.of(item));
        var updated = service.update(projectId, itemId, actor, request("상세 설계", start, start.plusDays(2)));
        assertEquals("상세 설계", updated.name());
        assertEquals(start.plusDays(2), updated.endDate());
        service.delete(projectId, itemId, actor);
        verify(items).delete(item);
    }
}
