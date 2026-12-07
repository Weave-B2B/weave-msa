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

    /** 이메일/비밀번호 로그인 자격. Google 연결 후에도 유지하며 평문은 저장하지 않는다. */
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

    public boolean isWithdrawn() { return authSubject != null && authSubject.startsWith("withdrawn:"); }

    /** 업무 데이터 FK는 유지하되 로그인 식별자와 기본 계정 정보는 비식별 처리한다. */
    public void withdraw() {
        authSubject = "withdrawn:" + userId;
        userName = "탈퇴한 사용자";
        email = null;
        passwordHash = null;
    }

    public boolean hasPasswordCredential() {
        return passwordHash != null && !passwordHash.isBlank();
    }

    /** 비밀번호 자격이 있는 계정만 변경한다. Google만 사용하는 계정은 제외한다. */
    public void changePassword(String newPasswordHash) {
        if (!hasPasswordCredential()) {
            throw new IllegalStateException("이메일/비밀번호 계정만 비밀번호를 바꿀 수 있습니다.");
        }
        this.passwordHash = newPasswordHash;
    }

    /** Google 연결은 사용자 ID·비밀번호·기본 프로필을 바꾸지 않는다. 호출 전 서비스에서 양쪽 자격을 검증한다. */
    public void linkGoogleIdentity(String authSubject) {
        if (!hasPasswordCredential() || authSubject == null || !authSubject.startsWith("google:")
                || authSubject.length() <= 7 || authSubject.length() > 255) {
            throw new IllegalStateException("Google 계정을 연결할 수 없습니다.");
        }
        if (this.authSubject != null && this.authSubject.startsWith("google:") && !this.authSubject.equals(authSubject)) {
            throw new IllegalStateException("이미 연결된 Google 계정은 교체할 수 없습니다.");
        }
        this.authSubject = authSubject;
    }

    public void updateGoogleProfile(String userName, String email) {
        // 연결된 이메일 계정의 로그인 주소·이름은 Google 프로필 갱신으로 덮어쓰지 않는다.
        if (hasPasswordCredential()) return;
        if (userName != null && !userName.isBlank()) {
            this.userName = userName;
        }
        if (email != null && !email.isBlank()) {
            this.email = email;
        }
    }
}
