package com.scare.backend.domain.user;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.ZoneOffset;

public record BodyMeasurementValues(@NotNull LocalDate date, Double weightKg,
                                    Double muscleKg, Double bodyFatPercent) {
    boolean valid() {
        // A calendar date entered in another time zone can be one day ahead of UTC.
        return date != null && !date.isBefore(LocalDate.of(1900, 1, 1))
                && !date.isAfter(LocalDate.now(ZoneOffset.UTC).plusDays(1))
                && (weightKg != null || muscleKg != null || bodyFatPercent != null)
                && validMass(weightKg) && validMass(muscleKg)
                && (bodyFatPercent == null || bodyFatPercent >= 0 && bodyFatPercent <= 100);
    }

    private static boolean validMass(Double value) {
        return value == null || value > 0 && value <= 1000;
    }
}
