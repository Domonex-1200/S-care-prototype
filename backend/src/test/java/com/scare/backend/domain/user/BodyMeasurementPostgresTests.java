package com.scare.backend.domain.user;

import com.scare.backend.BackendApplication;
import com.scare.backend.global.security.JwtPrincipal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "SCARE_BODY_PG_VERIFY", matches = "true")
class BodyMeasurementPostgresTests {
    @Test
    void v6UpgradesV5AndRetainsMeasurementsAcrossApplicationRestart() {
        assertEquals("jdbc:postgresql://127.0.0.1:55441/scare_body_check", System.getenv("DB_URL"));
        long id;
        String email = UUID.randomUUID() + "@example.test";
        try (var v5 = start("--spring.flyway.target=5", "--spring.jpa.hibernate.ddl-auto=none")) {
            id = v5.getBean(UserRepository.class).saveAndFlush(new UserEntity(email, "fixture-only")).getId();
        }
        var first = new BodyMeasurementValues(LocalDate.of(2025, 1, 10), 72.4, 30.5, 23.0);
        try (var upgraded = start()) {
            var account = upgraded.getBean(UserRepository.class).findById(id).orElseThrow();
            assertEquals(email, account.getEmail());
            upgraded.getBean(BodyMeasurementService.class).create(new JwtPrincipal(id, email, account.getRole()), first);
        }
        try (var restarted = start()) {
            var account = restarted.getBean(UserRepository.class).findById(id).orElseThrow();
            var principal = new JwtPrincipal(id, email, account.getRole());
            assertEquals(List.of(first), restarted.getBean(BodyMeasurementService.class).list(principal));
        }
    }

    private ConfigurableApplicationContext start(String... overrides) {
        var options = new java.util.ArrayList<>(List.of("--spring.profiles.active=postgresql"));
        options.addAll(List.of(overrides));
        return new SpringApplicationBuilder(BackendApplication.class)
                .properties("server.port=0", "spring.main.banner-mode=off", "logging.level.root=WARN")
                .run(options.toArray(String[]::new));
    }
}
