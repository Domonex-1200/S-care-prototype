package com.scare.backend.domain.posefeedback;

import com.scare.backend.global.security.JwtPrincipal;
import com.scare.backend.global.error.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/exercise-records")
public class PoseEvaluationController {
    private final PoseEvaluationService service;
    public PoseEvaluationController(PoseEvaluationService service) { this.service = service; }
    @GetMapping("/{recordId}/pose-evaluation")
    public PoseEvaluationResponse get(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String recordId,
            @RequestParam(defaultValue = "false") boolean includeAnalysis) {
        try { return service.get(principal, Long.parseLong(recordId), includeAnalysis); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
    @PostMapping("/{recordId}/pose-evaluation")
    public org.springframework.http.ResponseEntity<PoseEvaluationResponse> request(@AuthenticationPrincipal JwtPrincipal principal, @PathVariable String recordId) {
        try { return org.springframework.http.ResponseEntity.accepted().body(service.request(principal, Long.parseLong(recordId))); }
        catch (NumberFormatException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
    }
}
