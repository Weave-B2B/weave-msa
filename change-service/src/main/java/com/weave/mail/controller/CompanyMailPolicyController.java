package com.weave.mail.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.mail.service.CompanyMailPolicy;
import com.weave.mail.service.CompanyMailPolicy.Decision;
import com.weave.mail.service.CompanyMailPolicy.Mode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/mail/gmail/company-ai-policy")
public class CompanyMailPolicyController {
    private final CompanyMailPolicy policies;
    public record Update(@NotNull UUID companyId, @NotNull Mode mode, @NotNull @PositiveOrZero Long revision) {}

    @GetMapping
    public Decision read(CurrentMember actor) {
        return policies.read(actor);
    }

    @PutMapping
    public Decision update(CurrentMember actor, @Valid @RequestBody Update input) {
        return policies.update(actor, input.companyId(), input.mode(), input.revision());
    }
}
