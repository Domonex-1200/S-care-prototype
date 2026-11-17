package com.scare.backend.domain.auth.mail;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.function.Supplier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@EnableConfigurationProperties(EmailVerificationProperties.class)
public class EmailVerificationTransactions {
    private final Object[] locks = new Object[256];
    private final TransactionTemplate transaction;
    private final JdbcTemplate jdbc;
    private final boolean postgresql;

    public EmailVerificationTransactions(PlatformTransactionManager manager, JdbcTemplate jdbc, Environment env) {
        for (int i = 0; i < locks.length; i++) locks[i] = new Object();
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jdbc = jdbc;
        postgresql = env.acceptsProfiles(Profiles.of("postgresql"));
    }

    public static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public <T> T execute(String email, Supplier<T> work) {
        // Covers absent rows as well as existing ones, and holds through the actual DB commit.
        synchronized (locks[Math.floorMod(email.hashCode(), locks.length)]) {
            return transaction.execute(status -> {
                if (postgresql) {
                    // Transaction scoped DB lock also serializes multiple PostgreSQL app instances.
                    jdbc.query("select pg_advisory_xact_lock(?)", result -> {}, lockKey(email));
                }
                return work.get();
            });
        }
    }

    private static long lockKey(String email) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("scare-email-verification:" + email).getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest).getLong();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }
}
