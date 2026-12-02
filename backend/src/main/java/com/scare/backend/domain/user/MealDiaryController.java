package com.scare.backend.domain.user;

import com.scare.backend.global.security.JwtPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users/me/meal-diary")
class MealDiaryController {
    private final MealDiaryService service;

    MealDiaryController(MealDiaryService service) { this.service = service; }

    @GetMapping
    MealDiaryService.Snapshot get(@AuthenticationPrincipal JwtPrincipal principal) {
        return service.get(principal);
    }

    @PutMapping
    MealDiaryService.Snapshot save(@AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody SaveRequest request) {
        return service.save(principal, request.revision(), request.diary());
    }

    @PostMapping("/import")
    MealDiaryService.Snapshot importExisting(@AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ImportRequest request) {
        return service.importExisting(principal, request.importId(), request.diary());
    }

    record SaveRequest(@NotNull @PositiveOrZero Long revision, @NotNull @Valid MealDiaryValues diary) {}
    record ImportRequest(@NotNull UUID importId, @NotNull @Valid MealDiaryValues diary) {}
}
