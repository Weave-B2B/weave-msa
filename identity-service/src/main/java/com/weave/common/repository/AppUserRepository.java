package com.weave.common.repository;

import com.weave.common.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from AppUser u where u.userId = :userId")
    Optional<AppUser> findForCredentialUpdate(@org.springframework.data.repository.query.Param("userId") UUID userId);

    @org.springframework.data.jpa.repository.Query("select u.userId from AppUser u where u.authSubject = :subject")
    Optional<UUID> findUserIdByAuthSubject(@org.springframework.data.repository.query.Param("subject") String subject);

    Optional<AppUser> findByAuthSubject(String authSubject);
    /** Serialize password login with credential changes; do not issue a session from a stale password. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<AppUser> findByEmailIgnoreCase(String email);
    List<AppUser> findAllByEmailIgnoreCase(String email);
}
