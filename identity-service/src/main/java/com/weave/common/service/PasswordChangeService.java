package com.weave.common.service;
import com.weave.common.dto.PasswordChangeRequest;
import com.weave.common.dto.PasswordSettingsResponse;
import com.weave.common.entity.AppUser;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.exception.PasswordChangeErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.PasswordResetTokenRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class PasswordChangeService {
 private final AppUserRepository users;
 private final PasswordResetTokenRepository resetTokens;
 private final AuthSessionService sessions;
 private final PasswordEncoder encoder;
 private final Validator validator;
 private final Clock clock;
 public PasswordChangeService(AppUserRepository users,PasswordResetTokenRepository resetTokens,
   AuthSessionService sessions,PasswordEncoder encoder,Validator validator,Clock clock) {
  this.users=users;this.resetTokens=resetTokens;this.sessions=sessions;
  this.encoder=encoder;this.validator=validator;this.clock=clock;
 }
 @Transactional(readOnly=true)
 public PasswordSettingsResponse settings(UUID userId) {
  requireUserId(userId);
  var user=users.findById(userId).orElseThrow(()->new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
  boolean allowed=user.hasPasswordCredential();
  String provider=allowed?"PASSWORD":user.getAuthSubject()!=null && user.getAuthSubject().startsWith("google:")?"GOOGLE":"EXTERNAL";
  return new PasswordSettingsResponse(provider,allowed);
 }
 @Transactional
 public void change(UUID userId,PasswordChangeRequest request) {
  requireUserId(userId);
  if(request==null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
  var violations=validator.validate(request);
  if(!violations.isEmpty()) throw new BusinessException(GlobalErrorCode.INVALID_INPUT,violations.iterator().next().getMessage());
  PasswordPolicy.validate(request.newPassword());
  // Serialize password changes so two requests cannot both validate an obsolete password.
  AppUser user=users.findForCredentialUpdate(userId)
    .orElseThrow(()->new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
  if(!user.hasPasswordCredential()) throw new BusinessException(PasswordChangeErrorCode.PASSWORD_CHANGE_UNAVAILABLE);
  if(!encoder.matches(request.currentPassword(),user.getPasswordHash()))
   throw new BusinessException(PasswordChangeErrorCode.PASSWORD_CURRENT_INVALID);
  if(encoder.matches(request.newPassword(),user.getPasswordHash()))
   throw new BusinessException(PasswordChangeErrorCode.PASSWORD_UNCHANGED);
  user.changePassword(encoder.encode(request.newPassword()));
  users.save(user);
  var now=OffsetDateTime.now(clock);
  var pending=resetTokens.findAllByUserIdAndUsedAtIsNull(userId);
  pending.forEach(token->token.markUsed(now));resetTokens.saveAll(pending);
  sessions.revokeAllForUser(userId);
 }
 private void requireUserId(UUID userId) { if(userId==null) throw new BusinessException(GlobalErrorCode.UNAUTHORIZED); }
}
