package com.weave.project.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.weave.global.auth.*;
import com.weave.global.exception.BusinessException;
import com.weave.project.repository.*;
import com.weave.project.entity.Project;
import java.util.*;
import org.junit.jupiter.api.Test;

class ProjectPreferenceServiceTest {
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final ProjectMemberPreferenceRepository preferences = mock(ProjectMemberPreferenceRepository.class);
    private final ProjectAccessChecker access = mock(ProjectAccessChecker.class);
    private final ProjectPreferenceService service = new ProjectPreferenceService(projects, preferences, access);
    private final UUID id = UUID.randomUUID();
    private final CurrentMember actor = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);

    @Test void favoritesArePersonalAndRequireSameCompanyVisibility() {
        when(projects.findByProjectIdAndCompanyId(id, actor.companyId())).thenReturn(Optional.of(mock(Project.class)));
        service.favorite(id, actor, true);
        verify(preferences).setFavorite(id, actor.companyMemberId(), true);
        verifyNoInteractions(access);
    }
    @Test void foreignCompanyDoesNotCreatePreference() {
        assertThrows(BusinessException.class, () -> service.favorite(id, actor, true));
        verifyNoInteractions(preferences);
    }
    @Test void viewedProjectRequiresActualReadAccess() {
        doThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN)).when(access).getProjectAsMember(id, actor);
        assertThrows(BusinessException.class, () -> service.viewed(id, actor));
        verifyNoInteractions(preferences);
    }
}
