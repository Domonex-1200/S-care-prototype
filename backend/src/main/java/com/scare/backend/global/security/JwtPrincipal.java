package com.scare.backend.global.security;

import com.scare.backend.domain.user.Role;

public record JwtPrincipal(Long userId, String email, Role role) {
}
