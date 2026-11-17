package com.scare.backend.domain.user.dto;

import com.scare.backend.domain.user.Gender;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.PastOrPresent;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.LocalDate;

@Schema(description = "프로필 부분 수정. null 또는 생략한 필드는 기존 값을 유지합니다.")
public record ProfileUpdateRequest(
        @Size(max = 255) String nickname,
        Gender gender,
        @Schema(description = "키 (cm)") Double height,
        @Schema(description = "체중 (kg)") Double weight,
        @Schema(description = "생년월일", example = "1995-05-10") @PastOrPresent LocalDate birthDate) {
    @JsonIgnore
    @AssertTrue(message = "Height and weight must be finite and positive.")
    public boolean isBodyMeasurementsValid() {
        return (height == null || Double.isFinite(height) && height > 0)
                && (weight == null || Double.isFinite(weight) && weight > 0);
    }
}

