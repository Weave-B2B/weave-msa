package com.weave.common.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * app_user — G파트 소유 (ERD v0.6).
 * auth_subject에는 로그인 제공자와 제공자 고유 subject를 결합해 저장한다 (예: google:xxxxx).
 */
@Entity
@Table(name = "app_user")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "auth_subject", nullable = false, length = 255, unique = true)
    private String authSubject;

    @Column(name = "user_name", length = 100)
    private String userName;

    @Column(name = "email", length = 320)
    private String email;

    /** 이메일/비밀번호 계정에서만 사용한다. 평문 비밀번호는 저장하지 않는다. */
    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public static AppUser newGoogleUser(String authSubject, String userName, String email) {
        AppUser user = new AppUser();
        user.authSubject = authSubject;
        user.userName = userName;
        user.email = email;
        user.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        return user;
    }

    public static AppUser newPasswordUser(String userName, String email, String passwordHash) {
        AppUser user = new AppUser();
        user.authSubject = "password:" + UUID.randomUUID();
        user.userName = userName;
        user.email = email;
        user.passwordHash = passwordHash;
        user.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        return user;
    }

    public boolean hasPasswordCredential() {
        return passwordHash != null && !passwordHash.isBlank() && authSubject != null
                && authSubject.startsWith("password:");
    }

    /** 비밀번호 재설정. 이메일/비밀번호 계정만 호출한다 (Google 계정은 Google에서 관리) */
    public void changePassword(String newPasswordHash) {
        if (!hasPasswordCredential()) {
            throw new IllegalStateException("이메일/비밀번호 계정만 비밀번호를 바꿀 수 있습니다.");
        }
        this.passwordHash = newPasswordHash;
    }

    public void updateGoogleProfile(String userName, String email) {
        if (userName != null && !userName.isBlank()) {
            this.userName = userName;
        }
        if (email != null && !email.isBlank()) {
            this.email = email;
        }
    }
}
