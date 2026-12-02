package com.scare.backend.domain.user;

import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import com.scare.backend.global.security.JwtPrincipal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly = true)
class MealDiaryService {
    private final UserService users;
    private final MealDiaryRepository diaries;
    private final JsonMapper json;

    MealDiaryService(UserService users, MealDiaryRepository diaries, JsonMapper json) {
        this.users = users;
        this.diaries = diaries;
        this.json = json;
    }

    record Snapshot(long revision, MealDiaryValues diary) {}

    Snapshot get(JwtPrincipal principal) {
        return diaries.findById(users.currentUser(principal).getId()).map(this::snapshot)
                .orElseGet(() -> new Snapshot(0, MealDiaryValues.empty()));
    }

    @Transactional
    Snapshot save(JwtPrincipal principal, long expectedRevision, MealDiaryValues diary) {
        long userId = users.currentUserForWrite(principal).getId();
        var row = diaries.findById(userId).orElseGet(() -> new MealDiary(userId));
        var current = snapshot(row);
        requireValid(diary);
        // Repeated delivery after a lost response can acknowledge the already committed content.
        if (current.diary().equals(diary)) return current;
        if (current.revision() != expectedRevision) {
            throw new ApiException(HttpStatus.CONFLICT, "MEAL_DIARY_CHANGED", "Meal diary changed on another device.");
        }
        return store(row, diary, row.appliedImports());
    }

    @Transactional
    Snapshot importExisting(JwtPrincipal principal, UUID importId, MealDiaryValues legacy) {
        long userId = users.currentUserForWrite(principal).getId();
        var row = diaries.findById(userId).orElseGet(() -> new MealDiary(userId));
        var imported = json.readValue(row.appliedImports(), new TypeReference<Set<UUID>>() {});
        var current = snapshot(row);
        if (imported.contains(importId)) return current;
        requireValid(legacy);
        var merged = current.revision() == 0 ? legacy : merge(current.diary(), legacy);
        requireValid(merged);
        var updatedImports = new HashSet<>(imported);
        updatedImports.add(importId);
        return store(row, merged, json.writeValueAsString(updatedImports));
    }

    private static MealDiaryValues merge(MealDiaryValues current, MealDiaryValues legacy) {
        var entries = new LinkedHashMap<UUID, MealDiaryValues.Entry>();
        var previousDays = new HashSet<Long>();
        for (var entry : current.entries()) {
            entries.put(entry.id(), entry);
            previousDays.add(entry.day());
        }
        var completeDays = new HashSet<>(current.completeDays());
        for (var entry : legacy.entries()) {
            if (entries.putIfAbsent(entry.id(), entry) == null) {
                if (previousDays.contains(entry.day())) completeDays.remove(entry.day());
                else if (legacy.completeDays().contains(entry.day())) completeDays.add(entry.day());
            }
        }
        return new MealDiaryValues(current.goal(), current.excluded(), List.copyOf(entries.values()), completeDays);
    }

    private Snapshot snapshot(MealDiary row) {
        return new Snapshot(row.revision(),
                row.revision() == 0 ? MealDiaryValues.empty() : json.readValue(row.payload(), MealDiaryValues.class));
    }

    private Snapshot store(MealDiary row, MealDiaryValues diary, String imports) {
        row.replace(json.writeValueAsString(diary), imports);
        diaries.save(row);
        return new Snapshot(row.revision(), diary);
    }

    private static void requireValid(MealDiaryValues diary) {
        if (diary.entries().size() > 4000 || !diary.consistent())
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Invalid meal diary entries or days.");
    }
}
