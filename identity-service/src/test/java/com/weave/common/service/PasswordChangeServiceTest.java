package com.weave.common.service;
import com.weave.common.dto.PasswordChangeRequest;
import com.weave.common.entity.*;
import com.weave.common.exception.PasswordChangeErrorCode;
import com.weave.common.repository.*;
import com.weave.global.exception.BusinessException;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PasswordChangeServiceTest {
 static ValidatorFactory factory;
 AppUserRepository users=mock(AppUserRepository.class);
 PasswordResetTokenRepository tokens=mock(PasswordResetTokenRepository.class);
 AuthSessionService sessions=mock(AuthSessionService.class);
 PasswordEncoder encoder=mock(PasswordEncoder.class);
 AppUser user=mock(AppUser.class);
 UUID id=UUID.randomUUID();PasswordChangeService service;
 final String old="OldPassword-2026!",next="NewPassword-2026!";
 @BeforeAll static void validator(){factory=Validation.buildDefaultValidatorFactory();}
 @AfterAll static void close(){factory.close();}
 @BeforeEach void setup(){
  when(users.findById(id)).thenReturn(Optional.of(user));when(users.findForCredentialUpdate(id)).thenReturn(Optional.of(user));
  when(user.hasPasswordCredential()).thenReturn(true);when(user.getPasswordHash()).thenReturn("old-hash");
  when(encoder.matches(old,"old-hash")).thenReturn(true);when(encoder.encode(next)).thenReturn("new-hash");
  when(tokens.findAllByUserIdAndUsedAtIsNull(id)).thenReturn(List.of());
  service=new PasswordChangeService(users,tokens,sessions,encoder,factory.getValidator(),Clock.fixed(Instant.parse("2026-12-01T02:00:00Z"),ZoneOffset.UTC));
 }
 PasswordChangeRequest request(){return new PasswordChangeRequest(old,next,next);}
 @Test void passwordAccountCanChange(){assertTrue(service.settings(id).passwordChangeAllowed());assertEquals("PASSWORD",service.settings(id).provider());}
 @Test void googleAccountUsesProvider(){when(user.hasPasswordCredential()).thenReturn(false);when(user.getAuthSubject()).thenReturn("google:example");assertEquals("GOOGLE",service.settings(id).provider());assertFalse(service.settings(id).passwordChangeAllowed());}
 @Test void googleCannotChange(){when(user.hasPasswordCredential()).thenReturn(false);var ex=assertThrows(BusinessException.class,()->service.change(id,request()));assertEquals(PasswordChangeErrorCode.PASSWORD_CHANGE_UNAVAILABLE,ex.getErrorCode());verifyNoInteractions(encoder,sessions);}
 @Test void wrongCurrentPasswordDoesNotWrite(){var ex=assertThrows(BusinessException.class,()->service.change(id,new PasswordChangeRequest("wrong-password",next,next)));assertEquals(PasswordChangeErrorCode.PASSWORD_CURRENT_INVALID,ex.getErrorCode());verify(users,never()).save(any());verifyNoInteractions(sessions);}
 @Test void changedPasswordRevokesSessionsAndResetLinks(){var token=mock(PasswordResetToken.class);when(tokens.findAllByUserIdAndUsedAtIsNull(id)).thenReturn(List.of(token));service.change(id,request());verify(user).changePassword("new-hash");verify(users).save(user);verify(token).markUsed(any());verify(sessions).revokeAllForUser(id);}
 @Test void confirmationMismatchDoesNotTouchCredential(){assertThrows(BusinessException.class,()->service.change(id,new PasswordChangeRequest(old,next,"DifferentPassword-2026!")));verify(users,never()).findForCredentialUpdate(any());}
 @Test void samePasswordRejected(){var ex=assertThrows(BusinessException.class,()->service.change(id,new PasswordChangeRequest(old,old,old)));assertEquals(PasswordChangeErrorCode.PASSWORD_UNCHANGED,ex.getErrorCode());verifyNoInteractions(sessions);}
 @Test void shortPasswordRejected(){assertThrows(BusinessException.class,()->service.change(id,new PasswordChangeRequest(old,"Aa1!","Aa1!")));}
 @Test void utf8ByteLimitEnforced(){String longValue="한".repeat(25)+"Aa1!";assertThrows(BusinessException.class,()->service.change(id,new PasswordChangeRequest(old,longValue,longValue)));}
 @Test void anonymousRejected(){assertThrows(BusinessException.class,()->service.settings(null));assertThrows(BusinessException.class,()->service.change(null,request()));}
 @Test void requestDoesNotPrintSecrets(){assertFalse(request().toString().contains(old));assertFalse(request().toString().contains(next));}
}
