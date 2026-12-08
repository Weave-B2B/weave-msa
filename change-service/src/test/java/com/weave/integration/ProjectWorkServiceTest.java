package com.weave.integration;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.integration.service.*;
import com.weave.integration.config.IntegrationProperties;
import com.weave.integration.client.JiraCloudClient;
import com.weave.integration.entity.*;
import com.weave.integration.repository.ProjectIntegrationMappingRepository;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.global.exception.BusinessException;
import java.util.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
class ProjectWorkServiceTest {
    private final UUID actor=UUID.randomUUID(), project=UUID.randomUUID();
    private final ObjectMapper mapper=new ObjectMapper().findAndRegisterModules();
    private final JiraQueryService.JiraScopeView scope=new JiraQueryService.JiraScopeView(true,List.of("MONO"),"https://example.atlassian.net",null);
    private IntegrationTokenCipher cipher() {
        byte[] key=new byte[32]; new java.security.SecureRandom().nextBytes(key);
        return new IntegrationTokenCipher(new IntegrationProperties(Base64.getEncoder().encodeToString(key),null));
    }
    @Test void paginationCursorIsScopedToMemberProjectAndQuery() {
        var jira=mock(JiraQueryService.class);var cipher=cipher();var service=new ProjectWorkService(jira,cipher,mapper);
        when(jira.getScope(any(),any())).thenReturn(scope);
        when(jira.listWork(actor,project,"review",null)).thenReturn(new JiraQueryService.WorkPage(scope,List.of(),"next-secret",Instant.now()));
        var page=service.list(actor,project,"review",null);
        assertThat(page.nextCursor()).isNotNull().doesNotContain("next-secret");
        when(jira.listWork(actor,project,"review","next-secret")).thenReturn(new JiraQueryService.WorkPage(scope,List.of(),null,Instant.now()));
        assertThat(service.list(actor,project,"review",page.nextCursor()).nextCursor()).isNull();
        assertThatThrownBy(()->service.list(UUID.randomUUID(),project,"review",page.nextCursor())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.list(actor,UUID.randomUUID(),"review",page.nextCursor())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.list(actor,project,"changed",page.nextCursor())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.list(actor,project,"review","tampered")).isInstanceOf(BusinessException.class);
    }
    @Test void expiredCursorIsRejected() throws Exception {
        var jira=mock(JiraQueryService.class);var cipher=cipher();when(jira.getScope(actor,project)).thenReturn(scope);
        var cursor=new ProjectWorkService.Cursor(actor,project,scope.siteUrl(),scope.jiraProjects(),"","next",0);
        var value=cipher.encrypt(mapper.writeValueAsString(cursor));
        assertThatThrownBy(()->new ProjectWorkService(jira,cipher,mapper).list(actor,project,"",value)).isInstanceOf(BusinessException.class);
        verify(jira,never()).listWork(any(),any(),any(),any());
    }
    @Test void unconnectedProjectDoesNotContactJira() {
        var repo=mock(ProjectIntegrationMappingRepository.class);var integration=mock(JiraIntegrationService.class);var client=mock(JiraCloudClient.class);var auth=mock(RunAuthorizationGateway.class);
        when(repo.findByProjectIdAndCompanyMemberIdAndProvider(project,actor,IntegrationProvider.JIRA)).thenReturn(Optional.empty());
        var service=new JiraQueryService(repo,integration,client,auth);
        assertThat(service.listWork(actor,project,"",null).scope().connected()).isFalse();
        verify(auth).assertProjectAccess(actor,project);verifyNoInteractions(client);
    }
    @Test void linkedWorkReadsAreProjectScopedAndPreservePaginationAndDueDate() throws Exception {
        var repo=mock(ProjectIntegrationMappingRepository.class);var integration=mock(JiraIntegrationService.class);var client=mock(JiraCloudClient.class);var auth=mock(RunAuthorizationGateway.class);
        var connection=mock(ExternalOAuthConnection.class);UUID connectionId=UUID.randomUUID();when(connection.getConnectionId()).thenReturn(connectionId);when(connection.isActive()).thenReturn(true);
        var mapping=mock(ProjectIntegrationMapping.class);when(mapping.isEnabled()).thenReturn(true);when(mapping.getConnection()).thenReturn(connection);when(mapping.getExternalProjectKey()).thenReturn("MONO");when(mapping.getSiteId()).thenReturn("site");when(mapping.getSiteUrl()).thenReturn(scope.siteUrl());
        when(repo.findByProjectIdAndCompanyMemberIdAndProvider(project,actor,IntegrationProvider.JIRA)).thenReturn(Optional.of(mapping));
        when(integration.getValidAccessTokenByConnectionId(connectionId,false)).thenReturn("local-test-token");
        var raw=mapper.readTree("{\"key\":\"MONO-1\",\"fields\":{\"summary\":\"Review\",\"duedate\":\"2026-12-10\",\"status\":{\"name\":\"Done\",\"statusCategory\":{\"key\":\"done\"}}}}");
        when(client.searchPage(eq("local-test-token"),eq("site"),contains("project = MONO AND key = MONO-1"),anyList(),isNull())).thenReturn(new JiraCloudClient.SearchPage(List.of(raw),"next"));
        var result=new JiraQueryService(repo,integration,client,auth).listWork(actor,project,"MONO-1",null);
        assertThat(result.items().getFirst().dueDate()).isEqualTo("2026-12-10");assertThat(result.nextPageToken()).isEqualTo("next");
        assertThat(result.items().getFirst().issue().statusCategory()).isEqualTo("done");
    }
    @Test void permissionFailureIsNeverConvertedToEmptyWork() {
        var repo=mock(ProjectIntegrationMappingRepository.class);var auth=mock(RunAuthorizationGateway.class);var client=mock(JiraCloudClient.class);
        doThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN)).when(auth).assertProjectAccess(actor,project);
        var service=new JiraQueryService(repo,mock(JiraIntegrationService.class),client,auth);
        assertThatThrownBy(()->service.listWork(actor,project,"",null)).isInstanceOf(BusinessException.class);verifyNoInteractions(repo,client);
    }
}
