package com.scare.backend.global.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.scare.backend.domain.auth.AuthService;
import com.scare.backend.domain.auth.dto.EmailSendCodeRequest;
import com.scare.backend.domain.auth.dto.RefreshTokenRequest;
import com.scare.backend.domain.user.EmailVerificationRepository;
import com.scare.backend.domain.user.RefreshTokenEntity;
import com.scare.backend.domain.user.RefreshTokenRepository;
import com.scare.backend.domain.user.UserEntity;
import com.scare.backend.domain.user.UserRepository;
import com.scare.backend.domain.user.UserService;
import com.scare.backend.domain.user.UserStatus;
import com.scare.backend.domain.user.dto.PasswordChangeRequest;
import com.scare.backend.global.security.JwtPrincipal;
import com.scare.backend.global.security.JwtTokenProvider;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
class ServiceTransactionTests {
    @Autowired private AuthService authService;
    @Autowired private UserService userService;
    @Autowired private UserRepository users;
    @Autowired private EmailVerificationRepository verifications;
    @Autowired private BCryptPasswordEncoder encoder;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @MockitoSpyBean private RefreshTokenRepository refreshTokens;

    private UserEntity user;
    private JwtPrincipal principal;
    private String refresh;

    @BeforeEach
    void setUp() {
        user = new UserEntity(UUID.randomUUID() + "@example.com", encoder.encode("Current1!"));
        user.verifyEmail();
        users.saveAndFlush(user);
        principal = new JwtPrincipal(user.getId(), user.getEmail(), user.getRole());
        refresh = tokens.createRefreshToken(user.getId());
        refreshTokens.saveAndFlush(new RefreshTokenEntity(user.getId(), refresh,
                tokens.parseRefreshToken(refresh).getExpiration().toInstant()));
    }

    @Test
    void failedTokenRevocationRollsBackPasswordChange() {
        doThrow(new IllegalStateException("Simulated token deletion failure"))
                .when(refreshTokens).deleteAllByUserId(user.getId());

        assertThrows(IllegalStateException.class, () -> userService.changePassword(
                principal, new PasswordChangeRequest("Current1!", "Changed2@")));

        assertEquals(user.getPassword(), users.findById(user.getId()).orElseThrow().getPassword());
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
    }

    @Test
    void failedTokenRevocationRollsBackWithdrawal() {
        doThrow(new IllegalStateException("Simulated token deletion failure"))
                .when(refreshTokens).deleteAllByUserId(user.getId());

        assertThrows(IllegalStateException.class, () -> userService.withdraw(principal));

        assertEquals(UserStatus.ACTIVE, users.findById(user.getId()).orElseThrow().getStatus());
        assertTrue(refreshTokens.findByToken(refresh).isPresent());
    }

    @Test
    void failedRotationRestoresOriginalTokenWhenReplacementCannotBeSaved() {
        doThrow(new IllegalStateException("Simulated token insertion failure"))
                .when(refreshTokens).save(any(RefreshTokenEntity.class));

        assertThrows(IllegalStateException.class, () -> authService.reissue(new RefreshTokenRequest(refresh)));

        assertTrue(refreshTokens.findByToken(refresh).isPresent());
        assertEquals(1, refreshTokens.findAll().stream()
                .filter(token -> token.getUserId().equals(user.getId())).count());
    }

    @Test
    void verificationLoggingRunsAfterPersistenceContextAndTransactionAreReleased() {
        String unregisteredEmail = UUID.randomUUID() + "@example.com";
        Logger logger = (Logger) LoggerFactory.getLogger(AuthService.class);
        List<Boolean> activeTransactions = new ArrayList<>();
        List<Boolean> boundContexts = new ArrayList<>();
        var appender = new AppenderBase<ILoggingEvent>() {
            @Override
            protected void append(ILoggingEvent event) {
                activeTransactions.add(TransactionSynchronizationManager.isActualTransactionActive());
                boundContexts.add(TransactionSynchronizationManager.hasResource(entityManagerFactory));
            }
        };
        appender.start();
        logger.addAppender(appender);
        try {
            authService.sendCode(new EmailSendCodeRequest(unregisteredEmail));
            assertEquals(List.of(false), activeTransactions);
            assertEquals(List.of(false), boundContexts);
            assertTrue(verifications.findFirstByEmailOrderByIdDesc(unregisteredEmail).isPresent());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
