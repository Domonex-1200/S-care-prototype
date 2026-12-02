package com.scare.backend.domain.auth;

import com.scare.backend.domain.auth.mail.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.global.error.*;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.*;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.function.BiFunction;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
class PasswordRecoveryService {
    static final Duration LIFETIME = Duration.ofMinutes(5);
    static final Duration COOLDOWN = Duration.ofSeconds(30);
    private static final Duration GLOBAL_RATE_WINDOW = Duration.ofMinutes(1);
    private static final int MAX_ATTEMPTS = 5;
    private static final String SEND_LOCK = "password-recovery-send";
    private final ExecutorService deliveryQueue = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(24));
    private final SecureRandom random = new SecureRandom();
    private final PasswordRecoveryCodeRepository codes;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final BCryptPasswordEncoder encoder;
    private final EmailVerificationTransactions transactions;
    private final EmailCodeDelivery delivery;
    private final Clock clock;

    PasswordRecoveryService(PasswordRecoveryCodeRepository codes, UserRepository users,
            RefreshTokenRepository refreshTokens, BCryptPasswordEncoder encoder,
            EmailVerificationTransactions transactions, EmailCodeDelivery delivery, Clock clock) {
        this.codes = codes;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.transactions = transactions;
        this.delivery = delivery;
        this.clock = clock;
    }

    void request(String address) {
        String email = EmailVerificationTransactions.normalize(address);
        String key = key(email);
        String code = transactions.execute(SEND_LOCK, () -> transactions.execute(key, () -> {
            Instant now = clock.instant();
            var previous = codes.findById(key).orElse(null);
            if (previous != null && now.isBefore(previous.issuedAt.plus(COOLDOWN))) {
                throw new EmailResendTooSoonException(Duration.between(now, previous.issuedAt.plus(COOLDOWN)));
            }
            if (codes.countByIssuedAtAfter(now.minus(GLOBAL_RATE_WINDOW)) >= 30) {
                throw new EmailResendTooSoonException(GLOBAL_RATE_WINDOW);
            }
            String next;
            do { next = String.format(Locale.ROOT, "%08d", random.nextInt(100_000_000)); }
            while (previous != null && encoder.matches(next, previous.codeHash));
            codes.save(new PasswordRecoveryCode(key, encoder.encode(next), now));
            return next;
        }));
        try {
            deliveryQueue.execute(() -> {
                try {
                    var account = account(email);
                    if (account != null && eligible(account)) delivery.sendPasswordRecovery(account.getEmail(), code, LIFETIME);
                } catch (RuntimeException failure) {
                    org.slf4j.LoggerFactory.getLogger(getClass()).warn("Password recovery email delivery failed");
                }
            });
        } catch (RejectedExecutionException busy) {
            throw new ApiException(ErrorCode.EMAIL_DELIVERY_FAILED);
        }
    }

    void verify(String address, String code) {
        withValidCode(address, code, (challenge, user) -> null);
    }

    void reset(String address, String code, String newPassword) {
        withValidCode(address, code, (challenge, user) -> {
            if (encoder.matches(newPassword, user.getPassword())) return ErrorCode.PASSWORD_UNCHANGED;
            user.changePassword(encoder.encode(newPassword));
            refreshTokens.deleteAllByUserId(user.getId());
            challenge.consumed = true;
            return null;
        });
    }

    private void withValidCode(String address, String code,
            BiFunction<PasswordRecoveryCode, UserEntity, ErrorCode> action) {
        String email = EmailVerificationTransactions.normalize(address);
        String key = key(email);
        ErrorCode failure = transactions.execute(key, () -> {
            var challenge = codes.findById(key).orElse(null);
            if (challenge == null || challenge.consumed) return ErrorCode.EMAIL_INVALID_CODE;
            if (!clock.instant().isBefore(challenge.issuedAt.plus(LIFETIME))) return ErrorCode.EMAIL_CODE_EXPIRED;
            if (challenge.failedAttempts >= MAX_ATTEMPTS) return ErrorCode.EMAIL_VERIFICATION_LOCKED;
            if (!encoder.matches(code, challenge.codeHash)) {
                challenge.failedAttempts++;
                return ErrorCode.EMAIL_INVALID_CODE;
            }
            var user = account(email);
            if (user == null || !eligible(user)) return ErrorCode.EMAIL_INVALID_CODE;
            return action.apply(challenge, user);
        });
        if (failure != null) throw new ApiException(failure);
    }

    @org.springframework.scheduling.annotation.Scheduled(initialDelay = 3600000, fixedDelay = 3600000)
    void purgeExpired() {
        transactions.execute(SEND_LOCK, () -> {
            codes.deleteByIssuedAtBefore(clock.instant().minus(LIFETIME).minus(COOLDOWN));
            return null;
        });
    }

    @PreDestroy void stop() { deliveryQueue.shutdownNow(); }

    private UserEntity account(String email) {
        return users.findByEmail(email).orElseGet(() -> {
            var candidates = users.findAllByEmailIgnoreCase(email);
            return candidates.size() == 1 ? candidates.getFirst() : null;
        });
    }

    private static boolean eligible(UserEntity user) {
        return user.getStatus() == UserStatus.ACTIVE && user.getPassword() != null
                && Boolean.TRUE.equals(user.getEmailVerified());
    }

    private static String key(String email) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(email.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
