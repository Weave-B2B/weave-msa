package com.weave.identity.internal.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.weave.common.dto.MemberSummary;
import com.weave.common.dto.ProjectRole;
import com.weave.common.dto.ChangeRequestAction;
import com.weave.common.facade.CommonFacade;
import com.weave.common.facade.RolePermissionFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.identity.internal.IdentityInternalTokenInterceptor;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.DisplayName;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalProjectAccessControllerTest {
    private static final String TOKEN = UUID.randomUUID().toString();
    private final CommonFacade facade = mock(CommonFacade.class);
    private final RolePermissionFacade rolePermissions = mock(RolePermissionFacade.class);
    private MockMvc mvc;
    private final UUID company = UUID.randomUUID();
    private final UUID project = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new InternalProjectAccessController(facade, rolePermissions))
                .addInterceptors(new IdentityInternalTokenInterceptor(TOKEN))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("지원하는 권한 값을 대소문자 구분 없이 처리한다")
    void permissionChecksAcceptAllSupportedValuesCaseInsensitively() throws Exception {
        for (String permission : List.of("ACCESS", "APPROVE", "MANAGE", "access")) {
            mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                            + "\",\"projectId\":\"" + project + "\",\"permission\":\"" + permission + "\"}"))
                    .andExpect(status().isNoContent());
        }
        verify(facade, times(2)).assertProjectAccess(member, project);
        verify(facade).assertCanApprove(member, project);
        verify(facade).validateExecutionPermission(member, project);
    }

    @Test
    @DisplayName("원가 보기 권한은 권한 설정 판별을 따르고, 거부되면 403을 반환한다")
    void costReadDelegatesToRolePermissionFacade() throws Exception {
        String body = "{\"companyMemberId\":\"" + member + "\",\"projectId\":\"" + project + "\",\"permission\":\"COST_READ\"}";
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNoContent());
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(rolePermissions).assertCanReadCost(member, project);
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        verify(rolePermissions, times(2)).assertCanReadCost(member, project);
    }

    @Test
    @DisplayName("잘못된 권한과 필수 필드 누락은 400을 반환한다")
    void invalidPermissionAndMissingBodyFieldReturn400() throws Exception {
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                        + "\",\"projectId\":\"" + project + "\",\"permission\":\"NOPE\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"projectId\":\"" + project + "\",\"permission\":\"ACCESS\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                        + "\",\"permission\":\"ACCESS\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
    }

    @Test
    @DisplayName("AI 분석 조회 권한은 프로젝트 없이 관리자에게 허용한다")
    void aiAnalysisReadWithoutProjectAllowsManager() throws Exception {
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                        + "\",\"permission\":\"AI_ANALYSIS_READ\"}"))
                .andExpect(status().isNoContent());
        verify(facade).assertAiAnalysisReadAccess(member, null);
    }

    @Test
    @DisplayName("AI 분석 조회 권한은 프로젝트 없이 일반 사용자에게 404를 반환한다")
    void aiAnalysisReadWithoutProjectReturnsNotFoundForMember() throws Exception {
        doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "AI 분석을 찾을 수 없습니다.")).when(facade)
                .assertAiAnalysisReadAccess(member, null);
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                        + "\",\"permission\":\"AI_ANALYSIS_READ\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("GLOBAL_NOT_FOUND"));
        verify(facade).assertAiAnalysisReadAccess(member, null);
    }

    @Test
    @DisplayName("WRITE 권한은 읽기 전용(VIEWER)이 아닌지 행위자 ID로 확인한다")
    void writePermissionChecksReadOnlyByMember() throws Exception {
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                        + "\",\"projectId\":\"" + project + "\",\"permission\":\"WRITE\"}"))
                .andExpect(status().isNoContent());
        verify(facade).assertProjectNotReadOnly(member, project);

        doThrow(new BusinessException(com.weave.common.exception.ProjectPermissionErrorCode.PROJECT_READ_ONLY))
                .when(facade).assertProjectNotReadOnly(member, project);
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                        + "\",\"projectId\":\"" + project + "\",\"permission\":\"write\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Facade 권한 거부를 403으로 반환한다")
    void facadeForbiddenIsReturnedAs403() throws Exception {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(facade).assertProjectAccess(member, project);
        mvc.perform(post("/internal/v1/auth/project-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member
                        + "\",\"projectId\":\"" + project + "\",\"permission\":\"ACCESS\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_FORBIDDEN"));
    }

    @Test
    @DisplayName("멤버·역할·관리자·감사 API가 계약 필드를 사용한다")
    void projectMemberRoleManagersIdsAndAuditUseContractFields() throws Exception {
        UUID projectMember = UUID.randomUUID();
        when(facade.addProjectMemberForNewProject(company, project, member, ProjectRole.PM, actor)).thenReturn(projectMember);
        when(facade.getProjectRole(project, member)).thenReturn(java.util.Optional.of(ProjectRole.PM));
        when(facade.getProjectIdsOf(member)).thenReturn(Set.of(project));
        when(facade.getMemberJoinedAt(member)).thenReturn(java.time.OffsetDateTime.parse("2026-11-01T09:00:00Z"));
        when(facade.getProjectManagers(List.of(project))).thenReturn(Map.of(project,
                List.of(new MemberSummary(member, "Ada", "ada@example.com"))));
        String token = "X-Internal-Token";
        mvc.perform(post("/internal/v1/auth/project-members").header(token, TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyId\":\"" + company + "\",\"projectId\":\"" + project + "\",\"companyMemberId\":\"" + member
                        + "\",\"role\":\"PM\",\"addedBy\":\"" + actor + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.projectMemberId").value(projectMember.toString()));
        mvc.perform(get("/internal/v1/auth/project-members/role").header(token, TOKEN).param("projectId", project.toString()).param("companyMemberId", member.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("PM"));
        mvc.perform(get("/internal/v1/auth/members/" + member + "/project-ids").header(token, TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value(project.toString()));
        mvc.perform(get("/internal/v1/auth/members/" + member + "/joined-at").header(token, TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.joinedAt").value(org.hamcrest.Matchers.startsWith("2026-11-01T09:00")));
        mvc.perform(post("/internal/v1/auth/project-managers/query").header(token, TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"projectIds\":[\"" + project + "\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$['" + project + "'][0].companyMemberId").value(member.toString()))
                .andExpect(jsonPath("$['" + project + "'][0].memberName").value("Ada"));
        mvc.perform(post("/internal/v1/auth/audits").header(token, TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyId\":\"" + company + "\",\"projectId\":\"" + project + "\",\"targetType\":\"PROJECT\",\"targetId\":\"" + project
                        + "\",\"action\":\"UPDATE\",\"changedBy\":\"" + actor + "\",\"before\":{\"a\":1},\"after\":{\"a\":2},\"occurredAt\":\"2026-11-26T10:00:00+09:00\"}"))
                .andExpect(status().isNoContent());
        verify(facade).recordAudit(any());
    }

    @Test
    @DisplayName("구성원 요약 조회는 등록자 필드를 반환하고 토큰 없이는 401이다")
    void memberSummariesReturnContractFieldsAndRequireToken() throws Exception {
        when(facade.getMemberSummaries(List.of(member))).thenReturn(Map.of(member,
                new MemberSummary(member, "Ada", "ada@example.com")));
        mvc.perform(post("/internal/v1/auth/members/summaries/query").header("X-Internal-Token", TOKEN)
                .contentType("application/json").content("{\"companyMemberIds\":[\"" + member + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['" + member + "'].companyMemberId").value(member.toString()))
                .andExpect(jsonPath("$['" + member + "'].memberName").value("Ada"))
                .andExpect(jsonPath("$['" + member + "'].memberEmail").value("ada@example.com"));
        mvc.perform(post("/internal/v1/auth/members/summaries/query").contentType("application/json")
                .content("{\"companyMemberIds\":[\"" + member + "\"]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("승인자 조회는 내부 토큰과 MemberSummary 응답을 사용한다")
    void approversRequireInternalTokenAndReturnSummaries() throws Exception {
        when(facade.getApprovers(project)).thenReturn(List.of(new MemberSummary(member, "Ada", "ada@example.com")));

        mvc.perform(get("/internal/v1/auth/projects/" + project + "/approvers").header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].companyMemberId").value(member.toString()))
                .andExpect(jsonPath("$[0].memberName").value("Ada"))
                .andExpect(jsonPath("$[0].memberEmail").value("ada@example.com"));
        mvc.perform(get("/internal/v1/auth/projects/" + project + "/approvers"))
                .andExpect(status().isUnauthorized());
        verify(facade).getApprovers(project);
    }

    @Test
    @DisplayName("빈 역할은 204이고 토큰 누락·오류는 401이다")
    void missingRoleReturns204AndMissingOrWrongTokenReturns401() throws Exception {
        when(facade.getProjectRole(project, member)).thenReturn(java.util.Optional.empty());
        mvc.perform(get("/internal/v1/auth/project-members/role").header("X-Internal-Token", TOKEN).param("projectId", project.toString()).param("companyMemberId", member.toString()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/internal/v1/auth/members/" + member + "/project-ids")).andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/v1/auth/project-members").header("X-Internal-Token", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @EnumSource(ChangeRequestAction.class)
    @DisplayName("변경 요청 권한 검사는 다섯 action을 Facade에 전달한다")
    void changeRequestPermissionChecksAllActions(ChangeRequestAction action) throws Exception {
        mvc.perform(post("/internal/v1/auth/change-request-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member + "\",\"projectId\":\"" + project + "\",\"action\":\"" + action + "\"}"))
                .andExpect(status().isNoContent());
        verify(facade).assertChangeRequestPermission(member, project, action);
    }

    @Test
    @DisplayName("잘못된 변경 요청 action은 400과 입력 오류를 반환한다")
    void invalidChangeRequestActionReturnsBadRequest() throws Exception {
        mvc.perform(post("/internal/v1/auth/change-request-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member + "\",\"projectId\":\"" + project + "\",\"action\":\"NOPE\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
    }

    @Test
    @DisplayName("변경 요청 권한 거부는 403과 금지 코드를 반환한다")
    void changeRequestPermissionForbiddenIsReturnedAs403() throws Exception {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(facade).assertChangeRequestPermission(member, project, ChangeRequestAction.READ);
        mvc.perform(post("/internal/v1/auth/change-request-permissions/check").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"companyMemberId\":\"" + member + "\",\"projectId\":\"" + project + "\",\"action\":\"READ\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_FORBIDDEN"));
    }

    @Test
    @DisplayName("담당자 검증은 프로젝트와 담당자 식별자를 Facade에 전달한다")
    void assigneeValidationDelegates() throws Exception {
        mvc.perform(post("/internal/v1/auth/assignees/validate").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"projectId\":\"" + project + "\",\"assigneeMemberId\":\"" + member + "\"}"))
                .andExpect(status().isNoContent());
        verify(facade).validateAssignee(project, member);
    }

    @Test
    @DisplayName("담당자 검증의 금지 오류는 403으로 전달한다")
    void assigneeValidationForbiddenIsReturnedAs403() throws Exception {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(facade).validateAssignee(project, member);
        mvc.perform(post("/internal/v1/auth/assignees/validate").header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"projectId\":\"" + project + "\",\"assigneeMemberId\":\"" + member + "\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_FORBIDDEN"));
    }

    @Test
    @DisplayName("변경 요청 권한 검사 토큰이 없으면 401을 반환한다")
    void changeRequestPermissionRequiresToken() throws Exception { mvc.perform(post("/internal/v1/auth/change-request-permissions/check")).andExpect(status().isUnauthorized()); }

    @Test
    @DisplayName("담당자 검증 토큰이 없으면 401을 반환한다")
    void assigneeValidationRequiresToken() throws Exception { mvc.perform(post("/internal/v1/auth/assignees/validate")).andExpect(status().isUnauthorized()); }
}
