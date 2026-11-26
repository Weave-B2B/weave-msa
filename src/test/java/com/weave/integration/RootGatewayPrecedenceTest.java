package com.weave.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.common.integration.HttpProjectMembershipGateway;
import com.weave.common.integration.NotConnectedProjectMembershipGateway;
import com.weave.common.integration.ProjectMembershipGateway;
import com.weave.common.integration.RootProjectMembershipGateway;
import com.weave.project.facade.ProjectFacade;
import com.weave.integration.project.*;
import com.weave.project.integration.HttpProjectChangeRequestGateway;
import com.weave.project.integration.HttpProjectIdentityGateway;
import com.weave.project.integration.NotConnectedProjectChangeRequestGateway;
import com.weave.project.integration.NotConnectedProjectIdentityGateway;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.convert.ConversionService;
import com.weave.estimate.integration.*;
import com.weave.run.integration.*;
import com.weave.integration.change.*;

class RootGatewayPrecedenceTest {
    @Test @DisplayName("루트 프로젝트 identity 게이트웨이가 원격 게이트웨이보다 우선한다") void rootIdentityWins() { new ApplicationContextRunner().withUserConfiguration(RootProjectIdentityGateway.class, HttpProjectIdentityGateway.class, NotConnectedProjectIdentityGateway.class, Config.class).withPropertyValues("app.identity.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(RootProjectIdentityGateway.class, c.getBean(ProjectIdentityGateway.class).getClass()); }); }
    @Test @DisplayName("루트 change request 게이트웨이가 원격 게이트웨이보다 우선한다") void rootChangeWins() { new ApplicationContextRunner().withUserConfiguration(RootProjectChangeRequestGateway.class, HttpProjectChangeRequestGateway.class, NotConnectedProjectChangeRequestGateway.class, Config.class).withPropertyValues("app.change.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(RootProjectChangeRequestGateway.class, c.getBean(ProjectChangeRequestGateway.class).getClass()); }); }
    @Test @DisplayName("루트 membership 게이트웨이가 원격 게이트웨이보다 우선한다") void rootMembershipWins() { new ApplicationContextRunner().withUserConfiguration(RootProjectMembershipGateway.class, HttpProjectMembershipGateway.class, NotConnectedProjectMembershipGateway.class, Config.class).withPropertyValues("app.project.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(RootProjectMembershipGateway.class, c.getBean(ProjectMembershipGateway.class).getClass()); }); }
    @Test @DisplayName("루트 견적 인증 게이트웨이가 원격 게이트웨이보다 우선한다") void rootEstimateAuthorizationWins() { new ApplicationContextRunner().withUserConfiguration(FacadeEstimateAuthorizationGateway.class, HttpEstimateAuthorizationGateway.class, NotConnectedEstimateAuthorizationGateway.class, Config.class).withPropertyValues("app.identity.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeEstimateAuthorizationGateway.class, c.getBean(EstimateAuthorizationGateway.class).getClass()); }); }
    @Test @DisplayName("루트 실행 인증 게이트웨이가 원격 게이트웨이보다 우선한다") void rootRunAuthorizationWins() { new ApplicationContextRunner().withUserConfiguration(FacadeRunAuthorizationGateway.class, HttpRunAuthorizationGateway.class, NotConnectedRunAuthorizationGateway.class, Config.class).withPropertyValues("app.identity.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeRunAuthorizationGateway.class, c.getBean(RunAuthorizationGateway.class).getClass()); }); }
    @Test @DisplayName("루트 견적 프로젝트 게이트웨이가 원격 게이트웨이보다 우선한다") void rootEstimateProjectWins() { new ApplicationContextRunner().withUserConfiguration(FacadeEstimateProjectGateway.class, HttpEstimateProjectGateway.class, NotConnectedEstimateProjectGateway.class, Config.class).withPropertyValues("app.project.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeEstimateProjectGateway.class, c.getBean(EstimateProjectGateway.class).getClass()); }); }
    @Test @DisplayName("루트 실행 프로젝트 게이트웨이가 원격 게이트웨이보다 우선한다") void rootRunProjectWins() { new ApplicationContextRunner().withUserConfiguration(FacadeRunProjectGateway.class, HttpRunProjectGateway.class, NotConnectedRunProjectGateway.class, Config.class).withPropertyValues("app.project.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeRunProjectGateway.class, c.getBean(RunProjectGateway.class).getClass()); }); }
    @Test @DisplayName("루트 변경 identity 게이트웨이가 원격 게이트웨이보다 우선한다") void rootChangeIdentityWins() { new ApplicationContextRunner().withUserConfiguration(FacadeChangeIdentityGateway.class, com.weave.change.integration.HttpChangeIdentityGateway.class, com.weave.change.integration.NotConnectedChangeIdentityGateway.class, Config.class).withPropertyValues("app.identity.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeChangeIdentityGateway.class, c.getBean(com.weave.change.integration.ChangeIdentityGateway.class).getClass()); }); }
    @Test @DisplayName("루트 변경 프로젝트 게이트웨이가 원격 게이트웨이보다 우선한다") void rootChangeProjectWins() { new ApplicationContextRunner().withUserConfiguration(FacadeChangeProjectGateway.class, com.weave.change.integration.HttpChangeProjectGateway.class, com.weave.change.integration.NotConnectedChangeProjectGateway.class, Config.class).withPropertyValues("app.project.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeChangeProjectGateway.class, c.getBean(com.weave.change.integration.ChangeProjectGateway.class).getClass()); }); }
    @Test @DisplayName("루트 범위 identity 게이트웨이가 원격 게이트웨이보다 우선한다") void rootScopeIdentityWins() { new ApplicationContextRunner().withUserConfiguration(FacadeScopeIdentityGateway.class, com.weave.scope.integration.HttpScopeIdentityGateway.class, com.weave.scope.integration.NotConnectedScopeIdentityGateway.class, Config.class).withPropertyValues("app.identity.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeScopeIdentityGateway.class, c.getBean(com.weave.scope.integration.ScopeIdentityGateway.class).getClass()); }); }
    @Test @DisplayName("루트 범위 프로젝트 게이트웨이가 원격 게이트웨이보다 우선한다") void rootScopeProjectWins() { new ApplicationContextRunner().withUserConfiguration(FacadeScopeProjectGateway.class, com.weave.scope.integration.HttpScopeProjectGateway.class, com.weave.scope.integration.NotConnectedScopeProjectGateway.class, Config.class).withPropertyValues("app.project.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(FacadeScopeProjectGateway.class, c.getBean(com.weave.scope.integration.ScopeProjectGateway.class).getClass()); }); }
    @Configuration static class Config {
        @Bean ConversionService conversionService() { return ApplicationConversionService.getSharedInstance(); }
        @Bean CommonFacade commonFacade() { return mock(CommonFacade.class); }
        @Bean ChangeRequestFacade changeRequestFacade() { return mock(ChangeRequestFacade.class); }
        @Bean ProjectFacade projectFacade() { return mock(ProjectFacade.class); }
    }
}
