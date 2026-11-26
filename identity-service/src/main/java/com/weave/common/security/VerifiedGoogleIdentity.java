package com.weave.common.security;

public record VerifiedGoogleIdentity(
        String subject,
        String email,
        String name
) {
}
