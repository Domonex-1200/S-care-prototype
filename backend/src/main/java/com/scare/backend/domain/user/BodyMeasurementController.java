package com.scare.backend.domain.user;

import com.scare.backend.global.security.JwtPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users/me/body-measurements")
class BodyMeasurementController {
    private final BodyMeasurementService service;

    BodyMeasurementController(BodyMeasurementService service) {
        this.service = service;
    }

    @GetMapping
    List<BodyMeasurementValues> list(@AuthenticationPrincipal JwtPrincipal principal) {
        return service.list(principal);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    BodyMeasurementValues create(@AuthenticationPrincipal JwtPrincipal principal, @Valid @RequestBody BodyMeasurementValues values) {
        return service.create(principal, values);
    }

    @PutMapping("/{date}")
    BodyMeasurementValues edit(@AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @Valid @RequestBody BodyMeasurementValues values) {
        return service.edit(principal, date, values);
    }

    @DeleteMapping("/{date}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        service.delete(principal, date);
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void importExisting(@AuthenticationPrincipal JwtPrincipal principal, @Valid @RequestBody ImportRequest request) {
        service.importExisting(principal, request.records());
    }

    record ImportRequest(@NotNull @Size(min = 1, max = 200) List<@NotNull @Valid BodyMeasurementValues> records) {}
}
