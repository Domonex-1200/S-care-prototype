package com.scare.backend.domain.user;

import com.scare.backend.BackendApplication;
import com.scare.backend.global.security.JwtPrincipal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "SCARE_MEAL_PG_VERIFY", matches = "true")
class MealDiaryPostgresTests {
    @Test
    void migratesAnExistingAccountAndRetainsItsDiaryAfterRestart() {
        assertEquals("jdbc:postgresql://127.0.0.1:55457/scare_meal_check", System.getenv("DB_URL"));
        JwtPrincipal principal;
        try (var previous = start("--spring.flyway.target=6", "--spring.jpa.hibernate.ddl-auto=none")) {
            var user = new UserEntity(UUID.randomUUID() + "@example.test", "test-only");
            user.verifyEmail();
            var account = previous.getBean(UserRepository.class).saveAndFlush(user);
            principal = new JwtPrincipal(account.getId(), account.getEmail(), account.getRole());
        }
        long day = LocalDate.of(2026, 11, 22).toEpochDay();
        var diary = new MealDiaryValues(MealDiaryValues.Goal.MAINTENANCE, Set.of(MealDiaryValues.Food.EGG),
                List.of(new MealDiaryValues.Entry(UUID.randomUUID(), day, MealDiaryValues.Slot.LUNCH,
                        "현미밥", 180, 309.6, 5.58)), Set.of(day));
        try (var upgraded = start()) {
            var service = upgraded.getBean(MealDiaryService.class);
            assertEquals(0, service.get(principal).revision());
            assertEquals(1, service.save(principal, 0, diary).revision());
        }
        try (var restarted = start()) {
            var snapshot = restarted.getBean(MealDiaryService.class).get(principal);
            assertEquals(1, snapshot.revision());
            assertEquals(diary, snapshot.diary());
        }
    }

    private ConfigurableApplicationContext start(String... overrides) {
        var args = new java.util.ArrayList<>(List.of("--spring.profiles.active=postgresql"));
        args.addAll(List.of(overrides));
        return new SpringApplicationBuilder(BackendApplication.class)
                .properties("server.port=0", "spring.main.banner-mode=off", "logging.level.root=WARN")
                .run(args.toArray(String[]::new));
    }
}
