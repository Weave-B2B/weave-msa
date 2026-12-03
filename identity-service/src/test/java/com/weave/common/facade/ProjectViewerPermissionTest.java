package com.weave.common.facade;
import com.weave.common.repository.*;
import com.weave.common.entity.*;
import com.weave.common.service.AuditEventService;
import com.weave.common.integration.ProjectMembershipGateway;
import com.weave.common.dto.ProjectRole;
import com.weave.global.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ProjectViewerPermissionTest {
 final CompanyMemberRepository members=mock(CompanyMemberRepository.class);
 final ProjectMemberRepository assignments=mock(ProjectMemberRepository.class);
 final CommonFacade facade=new CommonFacade(members,assignments,mock(AuditEventService.class),mock(ProjectMembershipGateway.class));
 final UUID actor=UUID.randomUUID(), project=UUID.randomUUID();
 void role(UUID id,String role){var row=mock(ProjectMember.class);when(row.getProjectRole()).thenReturn(role);when(assignments.findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(id,actor)).thenReturn(Optional.of(row));}
 void active(){var member=mock(CompanyMember.class);when(member.getMemberStatus()).thenReturn("ACTIVE");when(members.findById(actor)).thenReturn(Optional.of(member));}
 @Test void viewerRoleIsNotConvertedToMember(){role(project,"VIEWER");assertEquals(ProjectRole.VIEWER,facade.getProjectRole(project,actor).orElseThrow());}
 @Test void viewerWriteReturnsSpecificError(){active();role(project,"VIEWER");var error=assertThrows(BusinessException.class,()->facade.assertProjectNotReadOnly(actor,project));assertEquals("COMMON_PROJECT_READ_ONLY",error.getErrorCode().getCode());}
 @Test void samePersonCanWriteTheirOtherPmProject(){active();role(project,"VIEWER");UUID other=UUID.randomUUID();role(other,"PM");assertThrows(BusinessException.class,()->facade.assertProjectNotReadOnly(actor,project));assertDoesNotThrow(()->facade.assertProjectNotReadOnly(actor,other));}
}
