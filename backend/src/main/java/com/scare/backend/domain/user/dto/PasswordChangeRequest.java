package com.scare.backend.domain.user.dto;

import com.scare.backend.domain.user.PasswordPolicy;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PasswordChangeRequest(
        @NotBlank
        @Schema(description = "현재 비밀번호", accessMode = Schema.AccessMode.WRITE_ONLY)
        String currentPassword,
        @NotBlank
        @Size(min = PasswordPolicy.MIN_NEW_PASSWORD_LENGTH, max = PasswordPolicy.MAX_NEW_PASSWORD_LENGTH)
        @Pattern(regexp = PasswordPolicy.NEW_PASSWORD_PATTERN, message = PasswordPolicy.NEW_PASSWORD_MESSAGE)
        @Schema(description = "8~20자의 영문 대소문자, 숫자, 특수문자를 포함한 새 비밀번호",
                accessMode = Schema.AccessMode.WRITE_ONLY)
        String newPassword) {
}
