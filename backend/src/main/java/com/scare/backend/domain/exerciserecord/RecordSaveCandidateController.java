package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.dto.RecordSaveCandidateResponse;
import com.scare.backend.global.security.JwtPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Additive contract proposal; existing create/list/detail routes remain unchanged. */
@RestController
@RequestMapping("/api/v1/exercise-records/save-candidates")
public class RecordSaveCandidateController {
    private final ExerciseRecordService service;
    public RecordSaveCandidateController(ExerciseRecordService service) { this.service = service; }

    @GetMapping("/{candidateId}")
    public RecordSaveCandidateResponse candidate(@AuthenticationPrincipal JwtPrincipal principal,
                                                @PathVariable String candidateId) {
        return service.candidate(principal, candidateId);
    }

    @PostMapping("/{candidateId}/discard")
    public RecordSaveCandidateResponse discard(@AuthenticationPrincipal JwtPrincipal principal,
                                              @PathVariable String candidateId) {
        return service.discard(principal, candidateId);
    }
}
