package com.scare.backend.domain.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

record MealDiaryValues(
        @NotNull Goal goal,
        @NotNull @Size(max = 6) Set<@NotNull Food> excluded,
        @NotNull @Size(max = 4000) List<@NotNull @Valid Entry> entries,
        @NotNull @Size(max = 4000) Set<@NotNull Long> completeDays
) {
    enum Goal { LOSS, MAINTENANCE, GAIN }
    enum Food { RICE, SWEET_POTATO, CHICKEN, TOFU, EGG, BROCCOLI }
    enum Slot { BREAKFAST, LUNCH, DINNER, SNACK }

    record Entry(@NotNull UUID id, @NotNull Long day, @NotNull Slot slot,
                 @NotBlank @Size(max = 80) String name, @Min(1) @Max(5000) Integer grams,
                 @NotNull @DecimalMin("0") @DecimalMax("10000") Double kcal,
                 @NotNull @DecimalMin("0") @DecimalMax("1000") Double protein) {}

    static MealDiaryValues empty() {
        return new MealDiaryValues(Goal.MAINTENANCE, Set.of(), List.of(), Set.of());
    }

    boolean consistent() {
        long firstDay = LocalDate.of(1900, 1, 1).toEpochDay();
        long latestDay = LocalDate.now(ZoneOffset.UTC).plusDays(1).toEpochDay();
        var ids = new HashSet<UUID>();
        var daysWithIntake = new HashSet<Long>();
        for (var entry : entries) {
            if (entry.day() < firstDay || entry.day() > latestDay || !ids.add(entry.id())) return false;
            if (entry.kcal() > 0) daysWithIntake.add(entry.day());
        }
        return daysWithIntake.containsAll(completeDays);
    }
}
