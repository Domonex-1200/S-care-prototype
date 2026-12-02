package com.scare.backend.domain.auth;

import com.scare.backend.domain.auth.dto.*;
import com.scare.backend.domain.auth.mail.*;
import com.scare.backend.domain.user.*;
import com.scare.backend.domain.user.dto.UserProfileResponse;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import com.scare.backend.global.security.JwtPrincipal;
import com.scare.backend.global.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.Duration;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AuthService {
    private final Clock clock;
    private final EmailVerificationProperties policy;
    private final EmailCodeDelivery delivery;
    private final EmailVerificationTransactions emailTransactions;
    private final SecureRandom random = new SecureRandom();
    private final UserRepository users;
    private final EmailVerificationRepository verifications;
    private final RefreshTokenRepository refreshTokens;
    private final BCryptPasswordEncoder encoder;
    private final JwtTokenProvider tokens;

    public AuthService(UserRepository users, EmailVerificationRepository verifications,
            RefreshTokenRepository refreshTokens, BCryptPasswordEncoder encoder, JwtTokenProvider tokens,
            Clock clock, EmailVerificationProperties policy, EmailCodeDelivery delivery,
            EmailVerificationTransactions emailTransactions) {
        this.clock = clock;
        this.policy = policy;
        this.delivery = delivery;
        this.emailTransactions = emailTransactions;
        this.users = users;
        this.verifications = verifications;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.tokens = tokens;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void sendCode(EmailSendCodeRequest request) {
        String email = EmailVerificationTransactions.normalize(request.email());
        String code = emailTransactions.execute(email, () -> {
            requireUnregisteredEmail(email);
            var previous = verifications.findFirstByEmailOrderByIdDesc(email);
            previous.ifPresent(verification -> {
                Instant allowedAt = verification.getCreatedAt().toInstant(ZoneOffset.UTC)
                        .plus(policy.resendCooldown());
                Instant now = clock.instant();
                if (policy.resendCooldownEnabled() && now.isBefore(allowedAt)) {
                    throw new EmailResendTooSoonException(Duration.between(now, allowedAt));
                }
            });
            String next;
            do {
                next = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            } while (previous.isPresent() && previous.get().getVerificationCode().equals(next));
            delivery.send(email, next, policy.codeLifetime());
            // A failed SMTP send leaves no new code or cooldown; expiry starts after acceptance.
            verifications.saveAndFlush(new EmailVerificationEntity(email, next,
                    clock.instant().plus(policy.codeLifetime())));
            return next;
        });
        delivery.afterCommit(email, code);
    }

    public EmailVerificationProperties verificationPolicy() { return policy; }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public EmailVerifyCodeResponse verifyCode(EmailVerifyCodeRequest request) {
        String email = EmailVerificationTransactions.normalize(request.email());
        // Return the failure from the transaction so failed-attempt updates COMMIT before throwing.
        VerificationOutcome outcome = emailTransactions.execute(email, () -> {
            requireUnregisteredEmail(email);
            EmailVerificationEntity verification = latestVerification(email);
            requireUnexpiredVerification(verification);
            if (verification.getFailedAttempts() >= 5) return new VerificationOutcome(null, ErrorCode.EMAIL_VERIFICATION_LOCKED);
            if (Boolean.TRUE.equals(verification.getVerified())) return new VerificationOutcome(null, ErrorCode.EMAIL_INVALID_CODE);
            if (!verification.getVerificationCode().equals(request.verificationCode())) {
                verification.failAttempt();
                return new VerificationOutcome(null, verification.getFailedAttempts() >= 5
                        ? ErrorCode.EMAIL_VERIFICATION_LOCKED : ErrorCode.EMAIL_INVALID_CODE);
            }
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String ticket = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            verification.verify(ticketHash(ticket));
            return new VerificationOutcome(new EmailVerifyCodeResponse(ticket), null);
        });
        if (outcome.error() != null) throw new ApiException(outcome.error());
        return outcome.response();
    }

    private record VerificationOutcome(EmailVerifyCodeResponse response, ErrorCode error) {}
    private static String ticketHash(String ticket) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(ticket.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UserProfileResponse signup(SignupRequest request) {
        String email = EmailVerificationTransactions.normalize(request.email());
        return emailTransactions.execute(email, () -> signupVerified(email, request.password(), request.verificationTicket()));
    }

    private UserProfileResponse signupVerified(String email, String password, String ticket) {
        if (password == null || password.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Password is required.");
        }
        requireUnregisteredEmail(email);
        if (!PasswordPolicy.validForSignup(password)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, PasswordPolicy.SIGNUP_MESSAGE);
        }
        EmailVerificationEntity verification = latestVerification(email);
        requireUnexpiredVerification(verification);
        if (!Boolean.TRUE.equals(verification.getVerified()) || ticket == null || ticket.length() > 128
                || verification.getVerificationTicketHash() == null
                || !java.security.MessageDigest.isEqual(ticketHash(ticket).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        verification.getVerificationTicketHash().getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            throw new ApiException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        UserEntity user = new UserEntity(email, encoder.encode(password),
                UserStatus.ACTIVE, Provider.LOCAL, null);
        user.verifyEmail();
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            throw duplicateUser();
        }
        // Remove history too: an older verified record must never become active after signup.
        verifications.deleteAllByEmail(email);
        return UserProfileResponse.from(user);
    }

    private void requireUnregisteredEmail(String email) {
        if (users.existsByEmailIgnoreCase(email)) throw duplicateUser();
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        // Keep exact lookup for accounts created before normalization was introduced.
        UserEntity user = users.findByEmail(request.email())
                .or(() -> users.findByEmail(EmailVerificationTransactions.normalize(request.email())))
                .orElseThrow(this::invalidCredentials);
        requireActiveUser(user);
        if (request.password() == null || request.password().isBlank() || user.getPassword() == null
                || PasswordPolicy.exceedsBcryptLimit(request.password())
                || !encoder.matches(request.password(), user.getPassword())) {
            throw invalidCredentials();
        }
        if (!Boolean.TRUE.equals(user.getEmailVerified())) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.EMAIL_NOT_VERIFIED);
        }
        return issueTokens(user, Boolean.TRUE.equals(request.rememberSession())
                ? Instant.now().plus(java.time.Duration.ofDays(7)) : null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TokenResponse googleLogin(GoogleIdentityVerifier.Identity identity) {
        return emailTransactions.execute(identity.email(), () -> {
            UserEntity user = users.findByProviderAndProviderId(Provider.GOOGLE, identity.subject()).orElse(null);
            if (user == null) {
                if (users.existsByEmailIgnoreCase(identity.email())) throw new ApiException(ErrorCode.GOOGLE_LINK_REQUIRED);
                if (!identity.authoritativeEmail()) throw new ApiException(ErrorCode.GOOGLE_EMAIL_UNSUPPORTED);
                user = new UserEntity(identity.email(), null, UserStatus.ACTIVE, Provider.GOOGLE, identity.subject());
                user.verifyEmail();
                try {
                    users.saveAndFlush(user);
                } catch (DataIntegrityViolationException conflict) {
                    throw new ApiException(ErrorCode.GOOGLE_LINK_REQUIRED);
                }
            } else {
                user = users.findForWrite(user.getId()).orElseThrow(this::invalidToken);
            }
            requireActiveUser(user);
            return issueTokens(user, null);
        });
    }

    @Transactional
    public UserProfileResponse linkGoogle(long userId, GoogleIdentityVerifier.Identity identity) {
        UserEntity user = users.findForWrite(userId).orElseThrow(this::invalidToken);
        requireActiveUser(user);
        if (user.getProvider() == Provider.GOOGLE && identity.subject().equals(user.getProviderId())) {
            return UserProfileResponse.from(user);
        }
        if (user.getProvider() != Provider.LOCAL || !Boolean.TRUE.equals(user.getEmailVerified())
                || !EmailVerificationTransactions.normalize(user.getEmail()).equals(identity.email())
                || users.findByProviderAndProviderId(Provider.GOOGLE, identity.subject()).isPresent()) {
            throw new ApiException(ErrorCode.GOOGLE_LINK_CONFLICT);
        }
        user.linkGoogle(identity.subject());
        try {
            return UserProfileResponse.from(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException conflict) {
            throw new ApiException(ErrorCode.GOOGLE_LINK_CONFLICT);
        }
    }

    @Transactional
    public TokenResponse reissue(RefreshTokenRequest request) {
        Claims claims = tokens.parseRefreshToken(request.refreshToken());
        RefreshTokenEntity stored = refreshTokens.findByToken(request.refreshToken())
                .orElseThrow(this::invalidToken);
        if (!stored.getExpiryDate().isAfter(Instant.now())) {
            throw new ApiException(ErrorCode.AUTH_TOKEN_EXPIRED);
        }
        if (!stored.getUserId().equals(claims.get("userId", Long.class))) {
            throw invalidToken();
        }
        UserEntity user = users.findById(stored.getUserId()).orElseThrow(this::invalidToken);
        requireActiveUser(user);
        // An atomic conditional delete lets only one concurrent rotation succeed.
        if (refreshTokens.deleteToken(stored.getId(), request.refreshToken()) != 1) {
            throw invalidToken();
        }
        Long rememberedUntil = claims.get("rememberedUntil", Long.class);
        return issueTokens(user, rememberedUntil == null ? null : Instant.ofEpochSecond(rememberedUntil));
    }

    @Transactional
    public void logout(RefreshTokenRequest request) {
        tokens.parseRefreshToken(request.refreshToken());
        refreshTokens.findByToken(request.refreshToken())
                .ifPresent(stored -> refreshTokens.deleteToken(stored.getId(), request.refreshToken()));
    }

    public UserProfileResponse getMe() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof JwtPrincipal principal)) {
            throw new ApiException(ErrorCode.AUTH_REQUIRED);
        }
        return UserProfileResponse.from(users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS)));
    }

    private void requireActiveUser(UserEntity user) {
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            throw new ApiException(ErrorCode.USER_WITHDRAWN);
        }
    }

    private TokenResponse issueTokens(UserEntity user, Instant rememberedUntil) {
        String access = tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
        String refresh = tokens.createRefreshToken(user.getId(), rememberedUntil);
        Instant expiry = tokens.parseRefreshToken(refresh).getExpiration().toInstant();
        refreshTokens.save(new RefreshTokenEntity(user.getId(), refresh, expiry));
        return new TokenResponse(access, refresh);
    }

    private EmailVerificationEntity latestVerification(String email) {
        return verifications.findFirstByEmailOrderByIdDesc(email)
                .orElseThrow(() -> new ApiException(ErrorCode.EMAIL_NOT_VERIFIED));
    }

    private void requireUnexpiredVerification(EmailVerificationEntity verification) {
        if (!verification.getExpiryDate().isAfter(clock.instant())) {
            throw new ApiException(ErrorCode.EMAIL_CODE_EXPIRED);
        }
    }

    private ApiException duplicateUser() {
        return new ApiException(ErrorCode.USER_ALREADY_EXISTS);
    }
    private ApiException invalidCredentials() {
        return new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS, "Email or password is invalid.");
    }
    private ApiException invalidToken() {
        return new ApiException(ErrorCode.AUTH_INVALID_TOKEN, "Refresh token is invalid or revoked.");
    }
}
