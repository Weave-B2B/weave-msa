package com.weave.common.dto;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.UUID;
public final class CompanyEmailVerificationDtos {
 private CompanyEmailVerificationDtos() {}
 public record Request(@NotBlank @Size(max=255) String companyName,
  @NotBlank @Size(max=100) String name, @NotBlank @Email @Size(max=320) String email,
  @NotBlank @Pattern(regexp="[0-9]{10}") String businessRegistrationNumber) {}
 public record Confirm(@NotBlank @Pattern(regexp="[0-9]{6}") String code) {}
 public record Status(UUID companyMemberId, boolean verified, String companyName,
  String name, String email, String businessRegistrationNumber,
  OffsetDateTime verifiedAt, OffsetDateTime codeExpiresAt, OffsetDateTime resendAvailableAt) {}
}
