package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.dto.*;
import com.scare.backend.global.security.JwtPrincipal;
import com.scare.backend.global.error.*;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.time.DateTimeException;
import java.util.function.Supplier;
import com.scare.backend.domain.exerciserecord.statistics.RecordDateRange;

@RestController
@RequestMapping("/api/v1/exercise-records")
public class ExerciseRecordController {
    private final ExerciseRecordService service;
    public ExerciseRecordController(ExerciseRecordService service) { this.service = service; }
    @PostMapping
    public ResponseEntity<ExerciseRecordResponse> create(@AuthenticationPrincipal JwtPrincipal principal,
            @RequestHeader(value = "X-Candidate-Id", required = false) String candidateId,
            @Valid @RequestBody ExerciseRecordCreateRequest request) {
        // Keep the original body usable; safe retries require a stable candidate header.
        if (candidateId == null) candidateId = java.util.UUID.randomUUID().toString();
        var record = service.create(principal, candidateId, request);
        return ResponseEntity.created(URI.create("/api/v1/exercise-records/" + record.recordId())).body(record);
    }
    @GetMapping
    public ExerciseRecordPage list(@AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") String page, @RequestParam(defaultValue = "20") String size,
            @RequestParam(required = false) String startDate, @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String timezone,
            @RequestParam(defaultValue = "false") boolean includePoseTrend) {
        var range = startDate == null && endDate == null && timezone == null ? null
                : dateQuery(() -> RecordDateRange.dates(startDate, endDate, timezone));
        try { return service.list(principal, Integer.parseInt(page), Integer.parseInt(size), range, includePoseTrend); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
    @GetMapping("/calendar")
    public ExerciseRecordCalendar calendar(@AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) String month, @RequestParam(required = false) String timezone) {
        return service.calendar(principal, dateQuery(() -> RecordDateRange.month(month, timezone)));
    }
    @GetMapping("/monthly-summary")
    public ExerciseRecordMonthlySummary monthlySummary(@AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) String month, @RequestParam(required = false) String timezone) {
        return service.monthlySummary(principal, dateQuery(() -> RecordDateRange.month(month, timezone)));
    }
    private static <T> T dateQuery(Supplier<T> query) {
        try { return query.get(); }
        catch (DateTimeException | IllegalArgumentException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
    @GetMapping("/{recordId}")
    public ExerciseRecordResponse detail(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String recordId) {
        try { return service.detail(principal, Long.parseLong(recordId)); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
}
