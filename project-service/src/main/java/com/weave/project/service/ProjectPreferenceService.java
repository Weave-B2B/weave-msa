package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.util.BusinessTime;
import com.weave.project.repository.ProjectMemberPreferenceRepository;
import com.weave.project.repository.ProjectRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @RequiredArgsConstructor
public class ProjectPreferenceService {
    private final ProjectRepository projects;
    private final ProjectMemberPreferenceRepository preferences;
    private final ProjectAccessChecker access;

    @Transactional
    public void favorite(UUID projectId, CurrentMember actor, boolean value) {
        // Favorites are personal metadata for projects visible in this company list.
        projects.findByProjectIdAndCompanyId(projectId, actor.companyId())
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        preferences.setFavorite(projectId, actor.companyMemberId(), value);
    }

    @Transactional
    public void viewed(UUID projectId, CurrentMember actor) {
        access.getProjectAsMember(projectId, actor);
        preferences.recordView(projectId, actor.companyMemberId(), BusinessTime.now());
    }
}
