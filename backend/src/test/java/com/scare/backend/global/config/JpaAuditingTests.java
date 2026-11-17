package com.scare.backend.global.config;

import com.scare.backend.domain.user.EmailVerificationEntity;
import com.scare.backend.domain.user.RefreshTokenEntity;
import com.scare.backend.domain.user.UserEntity;
import com.scare.backend.domain.user.dto.UserProfileResponse;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@DataJpaTest
@Import(JpaConfig.class)
class JpaAuditingTests {

    @Autowired private EntityManager entityManager;
    @MockitoBean(name = "auditingDateTimeProvider") private DateTimeProvider dateTimeProvider;

    @Test
    void allEntitiesReceiveCreationAndModificationTimesOnPersist() {
        LocalDateTime created = LocalDateTime.of(2026, 10, 5, 1, 0);
        when(dateTimeProvider.getNow()).thenReturn(Optional.of(created));
        UserEntity user = new UserEntity("audit@example.com", "encoded");
        RefreshTokenEntity token = new RefreshTokenEntity(1L, "token", Instant.now().plusSeconds(60));
        EmailVerificationEntity verification = new EmailVerificationEntity(
                "audit@example.com", "123456", Instant.now().plusSeconds(60));
        assertNull(user.getCreatedAt());
        assertNull(user.getUpdatedAt());
        entityManager.persist(user);
        entityManager.persist(token);
        entityManager.persist(verification);
        entityManager.flush();
        entityManager.clear();

        for (var entity : new com.scare.backend.global.entity.BaseTimeEntity[] {
                entityManager.find(UserEntity.class, user.getId()),
                entityManager.find(RefreshTokenEntity.class, token.getId()),
                entityManager.find(EmailVerificationEntity.class, verification.getId())}) {
            assertEquals(created, entity.getCreatedAt());
            assertEquals(created, entity.getUpdatedAt());
        }
    }

    @Test
    void updatesPreserveCreationTimeAndMapBothTimesToUtcResponse() {
        LocalDateTime created = LocalDateTime.of(2026, 10, 5, 1, 0);
        LocalDateTime updated = created.plusHours(1);
        when(dateTimeProvider.getNow()).thenReturn(Optional.of(created));
        UserEntity user = new UserEntity("update@example.com", "encoded");
        EmailVerificationEntity verification = new EmailVerificationEntity(
                "update@example.com", "123456", Instant.now().plusSeconds(60));
        entityManager.persist(user);
        entityManager.persist(verification);
        entityManager.flush();

        when(dateTimeProvider.getNow()).thenReturn(Optional.of(updated));
        user.updateProfile("updated", null, null, null, null);
        verification.verify();
        entityManager.flush();
        entityManager.clear();
        user = entityManager.find(UserEntity.class, user.getId());
        verification = entityManager.find(EmailVerificationEntity.class, verification.getId());
        assertEquals(created, user.getCreatedAt());
        assertEquals(updated, user.getUpdatedAt());
        assertEquals(created, verification.getCreatedAt());
        assertEquals(updated, verification.getUpdatedAt());
        UserProfileResponse response = UserProfileResponse.from(user);
        assertEquals(created.toInstant(ZoneOffset.UTC), response.createdAt());
        assertEquals(updated.toInstant(ZoneOffset.UTC), response.updatedAt());
    }
}
