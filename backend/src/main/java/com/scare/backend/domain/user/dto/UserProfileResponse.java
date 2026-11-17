package com.scare.backend.domain.user.dto;

import com.scare.backend.domain.user.Gender;
import com.scare.backend.domain.user.Provider;
import com.scare.backend.domain.user.Role;
import com.scare.backend.domain.user.UserEntity;
import com.scare.backend.domain.user.UserStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

public record UserProfileResponse(Long id, String email, Role role, Instant createdAt, Instant updatedAt,
        String nickname, Gender gender, Double height, Double weight, LocalDate birthDate,
        UserStatus status, Provider provider) {
    public static UserProfileResponse from(UserEntity user) {
        return new UserProfileResponse(user.getId(), user.getEmail(), user.getRole(),
                user.getCreatedAt().toInstant(ZoneOffset.UTC), user.getUpdatedAt().toInstant(ZoneOffset.UTC),
                user.getNickname(), user.getGender(), user.getHeight(), user.getWeight(), user.getBirthDate(),
                user.getStatus(), user.getProvider());
    }
}
