package com.weave.common.dto;
import jakarta.validation.constraints.*;
import java.util.Objects;
public record PasswordChangeRequest(
 @NotBlank @Size(max=72) String currentPassword,
 @NotBlank @Size(min=12,max=72) String newPassword,
 @NotBlank @Size(min=12,max=72) String newPasswordConfirmation
) {
 @AssertTrue(message="새 비밀번호와 확인 값이 일치하지 않습니다.")
 public boolean isConfirmationMatching() { return Objects.equals(newPassword,newPasswordConfirmation); }
 @Override public String toString() { return "PasswordChangeRequest[REDACTED]"; }
}
