package com.weave.common.service;

import com.weave.common.dto.GoogleAccountLinkRequest;
import com.weave.common.entity.AppUser;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.security.GoogleIdTokenVerifierService;
import com.weave.common.security.VerifiedGoogleIdentity;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoogleAccountLinkServiceTest {
    final AppUserRepository users = mock(AppUserRepository.class);
    final GoogleIdTokenVerifierService google = mock(GoogleIdTokenVerifierService.class);
    final PasswordEncoder passwords = mock(PasswordEncoder.class);
    final GoogleAccountLinkService service = new GoogleAccountLinkService(users, google, passwords);
    final UUID id = UUID.randomUUID();
    final AppUser user = AppUser.newPasswordUser("Existing name", "existing@example.invalid", "password-hash");
    final GoogleAccountLinkRequest request = new GoogleAccountLinkRequest("verified-token", "current-password");

    @BeforeEach void setup() {
        ReflectionTestUtils.setField(user, "userId", id);
        when(users.findForCredentialUpdate(id)).thenReturn(Optional.of(user));
        when(users.findById(id)).thenReturn(Optional.of(user));
        when(google.verify("verified-token")).thenReturn(new VerifiedGoogleIdentity("google-id", "EXISTING@example.invalid", "Google name"));
        when(passwords.matches("current-password", "password-hash")).thenReturn(true);
    }
    @Test void linksWithoutChangingIdentityPasswordOrPrimaryProfile() {
        service.link(id, request);
        assertEquals(id, user.getUserId());
        assertEquals("google:google-id", user.getAuthSubject());
        assertEquals("password-hash", user.getPasswordHash());
        assertTrue(user.hasPasswordCredential());
        user.updateGoogleProfile("Changed Google name", "changed@example.invalid");
        assertEquals("existing@example.invalid", user.getEmail());
        assertEquals("Existing name", user.getUserName());
        verify(users).saveAndFlush(user);
        assertTrue(service.status(id).linked());
        assertTrue(service.status(id).passwordLoginAvailable());
    }
    @Test void wrongPasswordDoesNotLink() {
        when(passwords.matches(anyString(), anyString())).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.link(id, request));
        assertTrue(user.getAuthSubject().startsWith("password:"));
        verify(users, never()).saveAndFlush(any());
    }
    @Test void differentGoogleEmailIsRejected() {
        when(google.verify(any())).thenReturn(new VerifiedGoogleIdentity("google-id", "another@example.invalid", null));
        assertEquals(CommonErrorCode.AUTH_GOOGLE_EMAIL_MISMATCH, assertThrows(BusinessException.class, () -> service.link(id, request)).getErrorCode());
        verify(users, never()).saveAndFlush(any());
    }
    @Test void anotherAccountOwningTheSubjectIsRejected() {
        var owner = AppUser.newGoogleUser("google:google-id", "Other", "old@example.invalid");
        ReflectionTestUtils.setField(owner, "userId", UUID.randomUUID());
        when(users.findByAuthSubject("google:google-id")).thenReturn(Optional.of(owner));
        assertEquals(CommonErrorCode.AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED, assertThrows(BusinessException.class, () -> service.link(id, request)).getErrorCode());
        verify(users, never()).saveAndFlush(any());
    }
    @Test void sameConnectionRetryIsIdempotentButDifferentGoogleReplacementIsDenied() {
        user.linkGoogleIdentity("google:google-id");
        when(users.findByAuthSubject("google:google-id")).thenReturn(Optional.of(user));
        service.link(id, request);
        verify(users, never()).saveAndFlush(any());
        when(google.verify(any())).thenReturn(new VerifiedGoogleIdentity("other-subject", user.getEmail(), null));
        assertEquals(CommonErrorCode.AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED, assertThrows(BusinessException.class, () -> service.link(id, request)).getErrorCode());
    }
    @Test void simultaneousUniqueConstraintViolationReturnsConflict() {
        doThrow(new DataIntegrityViolationException("auth_subject unique conflict")).when(users).saveAndFlush(any());
        assertEquals(CommonErrorCode.AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED, assertThrows(BusinessException.class, () -> service.link(id, request)).getErrorCode());
    }
    @Test void pureGoogleAccountCannotAcquireAnUnverifiedPasswordCredential() {
        when(users.findForCredentialUpdate(id)).thenReturn(Optional.of(AppUser.newGoogleUser("google:google-id", "Google", user.getEmail())));
        assertEquals(CommonErrorCode.AUTH_GOOGLE_LINK_NOT_ALLOWED, assertThrows(BusinessException.class, () -> service.link(id, request)).getErrorCode());
        verifyNoInteractions(passwords);
    }
    @Test void invalidOrExpiredGoogleTokenNeverChangesTheAccount() {
        when(google.verify(any())).thenThrow(new BusinessException(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID));
        assertEquals(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID, assertThrows(BusinessException.class, () -> service.link(id, request)).getErrorCode());
        verify(users, never()).findForCredentialUpdate(any());
        verify(users, never()).saveAndFlush(any());
    }
    @Test void unauthenticatedUserIsRejectedBeforeGoogleVerification() {
        assertEquals(GlobalErrorCode.UNAUTHORIZED, assertThrows(BusinessException.class, () -> service.link(null, request)).getErrorCode());
        verifyNoInteractions(google, users, passwords);
    }
    @Test void passwordsAndTokensAreRedactedFromDtoLogs() {
        assertFalse(request.toString().contains(request.idToken()));
        assertFalse(request.toString().contains(request.currentPassword()));
    }
    @Test void linkedPasswordCanStillBeChanged() {
        user.linkGoogleIdentity("google:google-id");
        user.changePassword("new-password-hash");
        assertEquals("new-password-hash", user.getPasswordHash());
        assertEquals("google:google-id", user.getAuthSubject());
        assertFalse(AppUser.newGoogleUser("google:pure", "Google", "pure@example.invalid").hasPasswordCredential());
    }
}
