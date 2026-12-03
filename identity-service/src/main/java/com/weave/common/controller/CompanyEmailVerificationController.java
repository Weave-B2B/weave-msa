package com.weave.common.controller;
import com.weave.common.dto.CompanyEmailVerificationDtos.*;
import com.weave.common.service.CompanyEmailVerificationService;
import com.weave.global.auth.CurrentMember;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/users/me/company-email-verification")
public class CompanyEmailVerificationController {
 private final CompanyEmailVerificationService service;
 public CompanyEmailVerificationController(CompanyEmailVerificationService service) { this.service=service; }
 @GetMapping public Status status(CurrentMember actor) { return service.status(actor); }
 @PostMapping @ResponseStatus(HttpStatus.ACCEPTED)
 public Status request(CurrentMember actor,@Valid @RequestBody Request request) { return service.request(actor,request); }
 @PostMapping("/confirm")
 public Status confirm(CurrentMember actor,@Valid @RequestBody Confirm request) { return service.confirm(actor,request.code()); }
}
