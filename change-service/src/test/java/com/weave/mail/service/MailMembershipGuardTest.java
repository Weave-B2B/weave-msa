package com.weave.mail.service;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.exception.*;
import com.weave.mail.entity.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class MailMembershipGuardTest {
 final ChangeIdentityGateway identity=mock(ChangeIdentityGateway.class);
 final MailMembershipGuard guard=new MailMembershipGuard(identity,Clock.systemUTC());
 MailConnection connection(){return MailConnection.connect(UUID.randomUUID(),"synthetic@example.invalid","encrypted-token",OffsetDateTime.now());}
 @Test void activeMemberWithNoProjectsIsStillActive(){var c=connection();when(identity.getProjectIdsOf(c.getCompanyMemberId())).thenReturn(Set.of());assertTrue(guard.allow(c));assertEquals("encrypted-token",c.getRefreshTokenEnc());}
 @Test void inactiveMemberStopsCollectionAndDiscardsToken(){var c=connection();when(identity.getProjectIdsOf(c.getCompanyMemberId())).thenThrow(new BusinessException(GlobalErrorCode.FORBIDDEN));assertFalse(guard.allow(c));assertEquals("",c.getRefreshTokenEnc());assertEquals(MailConnectionStatus.REVOKED,c.getConnectionStatus());}
 @Test void identityOutageFailsClosedWithoutPretendingUserLeft(){var c=connection();when(identity.getProjectIdsOf(c.getCompanyMemberId())).thenThrow(new IllegalStateException("identity unavailable"));assertThrows(IllegalStateException.class,()->guard.allow(c));assertEquals("encrypted-token",c.getRefreshTokenEnc());}
}
