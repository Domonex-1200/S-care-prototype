package com.scare.backend.domain.posefeedback;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "pose.evaluation.scheduler-enabled", matchIfMissing = true)
public class PoseEvaluationScheduling {
    private final PoseEvaluationWorker worker;
    public PoseEvaluationScheduling(PoseEvaluationWorker worker) { this.worker = worker; }
    @Scheduled(fixedDelayString = "${pose.evaluation.poll-ms:2000}", initialDelayString = "${pose.evaluation.poll-ms:2000}")
    public void poll() { worker.runBatch(); }
}
