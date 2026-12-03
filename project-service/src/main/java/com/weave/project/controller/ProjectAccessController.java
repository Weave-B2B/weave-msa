package com.weave.project.controller;
import com.weave.global.auth.CurrentMember;
import com.weave.project.service.ProjectAccessChecker;
import com.weave.project.integration.ProjectIdentityGateway;
import org.springframework.web.bind.annotation.*;
import lombok.RequiredArgsConstructor;
import java.util.UUID;
@RestController @RequiredArgsConstructor
public class ProjectAccessController {
 private final ProjectAccessChecker access;private final ProjectIdentityGateway identity;
 public record View(UUID projectId,String projectRole,boolean readOnly){}
 @GetMapping("/api/v1/projects/{projectId}/access")
 public View get(@PathVariable UUID projectId,CurrentMember actor){access.getProjectAsMember(projectId,actor);var role=identity.getCurrentProjectRole(projectId,actor.companyMemberId()).map(Enum::name).orElse("COMPANY_ADMIN");return new View(projectId,role,"VIEWER".equals(role));}
}
