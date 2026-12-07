package com.weave.common.service;

import com.weave.common.dto.GoogleAccountLinkRequest;
import com.weave.common.dto.GoogleAccountLinkStatus;
import com.weave.common.entity.AppUser;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.exception.PasswordChangeErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.security.GoogleIdTokenVerifierService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GoogleAccountLinkService {
    private final AppUserRepository users;
    private final GoogleIdTokenVerifierService google;
    private final PasswordEncoder passwords;

    public GoogleAccountLinkService(AppUserRepository users, GoogleIdTokenVerifierService google, PasswordEncoder passwords) {
        this.users = users; this.google = google; this.passwords = passwords;
    }

    @Transactional(readOnly = true)
    public GoogleAccountLinkStatus status(UUID userId) {
        requireUserId(userId);
        AppUser user = users.findById(userId).orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
        return new GoogleAccountLinkStatus(isGoogle(user), user.hasPasswordCredential());
    }

    @Transactional
    public void link(UUID userId, GoogleAccountLinkRequest request) {
        requireUserId(userId);
        if (request == null || request.currentPassword() == null || request.currentPassword().isBlank()
                || request.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        // Google 공개키 조회 중에는 사용자 행 잠금을 잡지 않는다. 서명·iss·aud·만료·email_verified 검증을 재사용한다.
        var identity = google.verify(request.idToken());
        String subject = "google:" + identity.subject();
        if (identity.subject() == null || identity.subject().isBlank() || subject.length() > 255) {
            throw new BusinessException(CommonErrorCode.GOOGLE_ID_TOKEN_INVALID);
        }
        AppUser user = users.findForCredentialUpdate(userId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
        if (!user.hasPasswordCredential()) throw new BusinessException(CommonErrorCode.AUTH_GOOGLE_LINK_NOT_ALLOWED);
        if (!passwords.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BusinessException(PasswordChangeErrorCode.PASSWORD_CURRENT_INVALID);
        }
        if (user.getEmail() == null || identity.email() == null || !user.getEmail().trim().equalsIgnoreCase(identity.email().trim())) {
            throw new BusinessException(CommonErrorCode.AUTH_GOOGLE_EMAIL_MISMATCH);
        }
        if (isGoogle(user) && !subject.equals(user.getAuthSubject())) {
            throw new BusinessException(CommonErrorCode.AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED);
        }
        var owner = users.findByAuthSubject(subject);
        if (owner.isPresent() && !userId.equals(owner.get().getUserId())) {
            throw new BusinessException(CommonErrorCode.AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED);
        }
        if (subject.equals(user.getAuthSubject())) return; // 같은 연결 재시도는 성공으로 처리한다.
        user.linkGoogleIdentity(subject);
        try {
            // 다른 사용자가 동시에 연결해도 DB의 기존 auth_subject UNIQUE가 최종적으로 보호한다.
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException conflict) {
            throw new BusinessException(CommonErrorCode.AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED);
        }
    }

    private boolean isGoogle(AppUser user) { return user.getAuthSubject() != null && user.getAuthSubject().startsWith("google:"); }
    private void requireUserId(UUID userId) { if (userId == null) throw new BusinessException(GlobalErrorCode.UNAUTHORIZED); }
}
