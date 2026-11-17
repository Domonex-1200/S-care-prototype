package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;

@Configuration(proxyBeanMethods = false)
public class AiPlusConfiguration {
    @Bean
    @ConditionalOnProperty(name = "pose.ai.mode", havingValue = "member", matchIfMissing = true)
    PoseAiFeedbackProvider memberAiPlus(AiConsentService consents, TigrisSettings settings) {
        var adapter = settings.available() ? new MemberGptFeedback(AiPlusFeedback.http(settings.apiKey, settings.timeout), settings.model) : null;
        return new MemberFeedbackProvider(consents, adapter);
    }
    @Bean
    @ConditionalOnProperty(name = "pose.ai.mode", havingValue = "synthetic-live")
    PoseAiFeedbackProvider syntheticAiPlus(Environment env, UserRepository users, JsonMapper mapper) {
        String key = env.getProperty("AIPLUS_API_KEY", "");
        String model = env.getProperty("AIPLUS_MODEL", "");
        String email = env.getProperty("AIPLUS_SYNTHETIC_EMAIL", "");
        if (!validEnvironment(env, key, model, email)) {
            org.slf4j.LoggerFactory.getLogger(AiPlusConfiguration.class).warn(
                    "AI+ synthetic mode disabled: required local profile, isolated DB, loopback binding or environment configuration missing.");
            return (owner, request, score) -> new AiPlusFeedback.Result(AiPlusFeedback.State.CONFIGURATION_ERROR, "", List.of());
        }
        try (var stream = getClass().getResourceAsStream("/posefeedback/approved-squat-2x12-request.json")) {
            var approved = mapper.readValue(Objects.requireNonNull(stream), ExerciseRecordCreateRequest.class);
            var adapter = new AiPlusFeedback(AiPlusFeedback.http(key), model);
            return new SyntheticAiPlusProvider(approved, id -> users.findById(id)
                    .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.getEmail().equals(email)).isPresent(), adapter);
        } catch (java.io.IOException e) { throw new IllegalStateException("Approved synthetic fixture resource missing"); }
    }
    static boolean validEnvironment(Environment env, String key, String model, String email) {
        return env.matchesProfiles("aiplus-synthetic") && env.matchesProfiles("postgresql")
                && "jdbc:postgresql://localhost:5433/scare_db".equals(env.getProperty("spring.datasource.url"))
                && "127.0.0.1".equals(env.getProperty("server.address"))
                && env.getProperty("pose.evaluation.pilot-enabled", Boolean.class, false)
                && !key.isBlank() && model.matches("[A-Za-z0-9._:-]{1,80}")
                && email.matches("aiplus-synthetic-[a-zA-Z0-9._-]+@example\\.com");
    }
}
