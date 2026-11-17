package com.scare.backend.global.health;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Process probe only: no user data, configuration or external API calls. */
@RestController
public class ServiceHealthController {
    @GetMapping("/status/live")
    public Map<String, String> live() {
        return Map.of("status", "UP");
    }
}
