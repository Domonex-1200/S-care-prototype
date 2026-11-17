package com.scare.backend.domain.routineexecution;

import com.scare.backend.domain.routine.dto.RoutinePage;
import com.scare.backend.domain.routineexecution.dto.RoutineExecutionDtos.*;
import com.scare.backend.global.error.*;
import com.scare.backend.global.security.JwtPrincipal;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/routine-executions")
public class RoutineExecutionController {
    private final RoutineExecutionService service;
    public RoutineExecutionController(RoutineExecutionService service) { this.service = service; }
    @PostMapping
    public ResponseEntity<Response> start(@AuthenticationPrincipal JwtPrincipal principal, @RequestBody StartRequest request,
            @RequestHeader(value = "X-Execution-Key", required = false) String key) {
        var execution = service.start(principal, request, key);
        return ResponseEntity.created(URI.create("/api/v1/routine-executions/"+execution.executionId())).body(execution);
    }
    @GetMapping("/current")
    public Current current(@AuthenticationPrincipal JwtPrincipal principal) { return service.current(principal); }
    @GetMapping
    public RoutinePage<Response> history(@AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") String page, @RequestParam(defaultValue = "20") String size) {
        try { return service.history(principal, Integer.parseInt(page), Integer.parseInt(size)); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
    @GetMapping("/{executionId}")
    public Response detail(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String executionId) {
        return service.detail(principal, number(executionId));
    }
    @PostMapping("/{executionId}/authority-check")
    public AuthorityCheck checkAuthority(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String executionId,
            @RequestHeader(value = "X-Execution-Key", required = false) String key,
            @RequestHeader(value = "X-Execution-Authority-Version", required = false) String version) {
        return service.checkAuthority(principal, number(executionId), key, version == null ? null : number(version));
    }
    @PostMapping("/{executionId}/commands")
    public Receipt command(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String executionId,
            @RequestBody Command command,
            @RequestHeader(value = "X-Execution-Key", required = false) String key,
            @RequestHeader(value = "X-Execution-Authority-Version", required = false) String version) {
        return service.command(principal, number(executionId), command, key, version == null ? null : number(version));
    }
    private static long number(String value) {
        try { return Long.parseLong(value); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
}
