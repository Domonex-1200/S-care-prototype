package com.scare.backend.global.config;

import com.scare.backend.domain.exerciserecord.ExerciseRecordEntity;
import com.scare.backend.domain.user.*;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class DatabaseMappingTests {
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void committedEntitiesRoundTripAcrossTransactions() {
        var tx = new TransactionTemplate(transactionManager);
        Instant instant = Instant.parse("2026-11-09T23:59:59.123456Z");
        String payload = "{\"repetitionCount\":0,\"holdDurationMs\":null,\"score\":null,\"note\":\"한글 운동 💪\",\"padding\":\""
                + "자세".repeat(20000) + "\"}";
        String key = UUID.randomUUID().toString();
        Long[] ids = tx.execute(status -> {
            var user = new UserEntity(key + "@example.com", null, UserStatus.ACTIVE, Provider.GOOGLE, key);
            user.updateProfile("운동 초보 💪", null, null, null, null);
            em.persist(user);
            var record = new ExerciseRecordEntity(user, key, instant, payload);
            em.persist(record);
            var email = new EmailVerificationEntity(key + "@example.com", "123456", instant);
            em.persist(email);
            var refresh = new RefreshTokenEntity(user.getId(), key, instant);
            em.persist(refresh);
            em.flush();
            return new Long[]{user.getId(), record.getId(), email.getId(), refresh.getId()};
        });
        try {
            tx.executeWithoutResult(status -> {
                for (Long id : ids) assertThat(id).isPositive();
                var user = em.find(UserEntity.class, ids[0]);
                assertThat(user.getPassword()).isNull();
                assertThat(user.getHeight()).isNull();
                assertThat(user.getNickname()).isEqualTo("운동 초보 💪");
                assertThat(user.getCreatedAt()).isNotNull();
                var record = em.find(ExerciseRecordEntity.class, ids[1]);
                assertThat(record.getPayload()).isEqualTo(payload);
                assertThat(em.createQuery("select r.startedAt from ExerciseRecordEntity r where r.id = :id", Instant.class)
                        .setParameter("id", ids[1]).getSingleResult()).isEqualTo(instant);
                assertThat(record.getCreatedAt()).isNotNull();
                assertThat(em.find(EmailVerificationEntity.class, ids[2]).getExpiryDate()).isEqualTo(instant);
                assertThat(em.find(RefreshTokenEntity.class, ids[3]).getExpiryDate()).isEqualTo(instant);
            });
        } finally {
            tx.executeWithoutResult(status -> {
                em.remove(em.find(ExerciseRecordEntity.class, ids[1]));
                em.remove(em.find(EmailVerificationEntity.class, ids[2]));
                em.remove(em.find(RefreshTokenEntity.class, ids[3]));
                em.remove(em.find(UserEntity.class, ids[0]));
            });
        }
    }
}
