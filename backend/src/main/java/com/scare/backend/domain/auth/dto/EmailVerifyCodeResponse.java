package com.scare.backend.domain.auth.dto;

/** Short-lived bearer proof. Never log this response. */
public record EmailVerifyCodeResponse(String verificationTicket) {}
