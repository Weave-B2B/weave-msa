package com.weave.common.repository;

import com.weave.common.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {
    Optional<AppUser> findByAuthSubject(String authSubject);
    Optional<AppUser> findByEmailIgnoreCase(String email);
    List<AppUser> findAllByEmailIgnoreCase(String email);
}
