package com.scare.backend.domain.routine;

import com.scare.backend.domain.routine.dto.*;
import com.scare.backend.global.error.*;
import com.scare.backend.global.security.JwtPrincipal;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class RoutineController {
    private final RoutineService service;
    public RoutineController(RoutineService service) { this.service = service; }

    @PostMapping("/routines")
    public ResponseEntity<RoutineResponse> create(@AuthenticationPrincipal JwtPrincipal principal,
                                                 @RequestBody RoutineWriteRequest request) {
        return created(service.create(principal, request));
    }
    @GetMapping("/routines")
    public RoutinePage<RoutineResponse> list(@AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") String page, @RequestParam(defaultValue = "20") String size) {
        return service.list(principal, number(page), number(size));
    }
    @GetMapping("/routines/{routineId}")
    public RoutineResponse detail(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String routineId) {
        return service.detail(principal, id(routineId));
    }
    @PutMapping("/routines/{routineId}")
    public RoutineResponse update(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String routineId,
                                  @RequestBody RoutineWriteRequest request) {
        return service.update(principal, id(routineId), request);
    }
    @DeleteMapping("/routines/{routineId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String routineId,
                                      @RequestParam(required = false) String expectedRevision) {
        service.delete(principal, id(routineId), expectedRevision == null ? null : id(expectedRevision));
        return ResponseEntity.noContent().build();
    }
    @GetMapping("/routine-templates")
    public RoutinePage<RoutineTemplateResponse> templates(@AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "0") String page, @RequestParam(defaultValue = "20") String size) {
        return service.templates(principal, number(page), number(size));
    }
    @GetMapping("/routine-templates/{templateId}")
    public RoutineTemplateResponse template(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String templateId) {
        return service.template(principal, id(templateId));
    }
    @PostMapping("/routine-templates/{templateId}/copies")
    public ResponseEntity<RoutineResponse> copy(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String templateId,
                                               @RequestBody RoutineCopyRequest request) {
        return created(service.copy(principal, id(templateId), request));
    }
    private static ResponseEntity<RoutineResponse> created(RoutineResponse response) {
        return ResponseEntity.created(URI.create("/api/v1/routines/" + response.routineId())).body(response);
    }
    private static long id(String value) {
        try { return Long.parseLong(value); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
    private static int number(String value) {
        try { return Integer.parseInt(value); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
}
