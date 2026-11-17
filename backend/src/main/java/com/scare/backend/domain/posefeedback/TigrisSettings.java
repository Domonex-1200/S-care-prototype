package com.scare.backend.domain.posefeedback;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.Set;

/** Fixed guide endpoint; clients cannot choose an upstream URL or a model. */
@Component
public class TigrisSettings {
    static final Set<String> GPT_MODELS = Set.of("gpt-6-sol", "gpt-6-luna", "gpt-6-astra", "gpt-6.1-sol", "gpt-5.4", "gpt-5.6-luna");
    final String apiKey;
    final String model;
    final Duration timeout;
    final boolean memberMode;
    public TigrisSettings(Environment env) {
        apiKey = env.getProperty("AIPLUS_API_KEY", "").strip();
        model = env.getProperty("AIPLUS_MODEL", "gpt-6-sol").strip();
        timeout = Duration.ofSeconds(Math.max(5, Math.min(180, env.getProperty("AIPLUS_TIMEOUT", Integer.class, 180))));
        memberMode = "member".equals(env.getProperty("pose.ai.mode", "member"));
    }
    public boolean available() { return memberMode && !apiKey.isBlank() && GPT_MODELS.contains(model); }
    public String model() { return model; }
}
