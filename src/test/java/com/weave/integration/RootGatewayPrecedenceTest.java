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

class RootGatewayPrecedenceTest {
    @Test @DisplayName("루트 프로젝트 identity 게이트웨이가 원격 게이트웨이보다 우선한다") void rootIdentityWins() { new ApplicationContextRunner().withUserConfiguration(RootProjectIdentityGateway.class, HttpProjectIdentityGateway.class, NotConnectedProjectIdentityGateway.class, Config.class).withPropertyValues("app.identity.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(RootProjectIdentityGateway.class, c.getBean(ProjectIdentityGateway.class).getClass()); }); }
    @Test @DisplayName("루트 change request 게이트웨이가 원격 게이트웨이보다 우선한다") void rootChangeWins() { new ApplicationContextRunner().withUserConfiguration(RootProjectChangeRequestGateway.class, HttpProjectChangeRequestGateway.class, NotConnectedProjectChangeRequestGateway.class, Config.class).withPropertyValues("app.change.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(RootProjectChangeRequestGateway.class, c.getBean(ProjectChangeRequestGateway.class).getClass()); }); }
    @Test @DisplayName("루트 membership 게이트웨이가 원격 게이트웨이보다 우선한다") void rootMembershipWins() { new ApplicationContextRunner().withUserConfiguration(RootProjectMembershipGateway.class, HttpProjectMembershipGateway.class, NotConnectedProjectMembershipGateway.class, Config.class).withPropertyValues("app.project.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertEquals(RootProjectMembershipGateway.class, c.getBean(ProjectMembershipGateway.class).getClass()); }); }
    @Configuration static class Config {
        @Bean ConversionService conversionService() { return ApplicationConversionService.getSharedInstance(); }
        @Bean CommonFacade commonFacade() { return mock(CommonFacade.class); }
        @Bean ChangeRequestFacade changeRequestFacade() { return mock(ChangeRequestFacade.class); }
        @Bean ProjectFacade projectFacade() { return mock(ProjectFacade.class); }
    }
}
