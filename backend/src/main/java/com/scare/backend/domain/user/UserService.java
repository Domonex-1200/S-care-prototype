package com.scare.backend.domain.user;

import com.scare.backend.domain.user.dto.PasswordChangeRequest;
import com.scare.backend.domain.user.dto.ProfileUpdateRequest;
import com.scare.backend.domain.user.dto.UserProfileResponse;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import com.scare.backend.global.security.JwtPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class UserService {
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final BCryptPasswordEncoder encoder;
    private final com.scare.backend.domain.posefeedback.AiConsentService aiConsents;

    public UserService(UserRepository users, RefreshTokenRepository refreshTokens, BCryptPasswordEncoder encoder, com.scare.backend.domain.posefeedback.AiConsentService aiConsents) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.aiConsents = aiConsents;
    }

    public UserProfileResponse getMe(JwtPrincipal principal) {
        return UserProfileResponse.from(currentUser(principal));
    }

    @Transactional
    public UserProfileResponse updateProfile(JwtPrincipal principal, ProfileUpdateRequest request) {
        UserEntity user = currentUser(principal);
        user.updateProfile(request.nickname(), request.gender(), request.height(), request.weight(), request.birthDate());
        users.flush(); // Populate the audited updatedAt before mapping the response.
        return UserProfileResponse.from(user);
    }

    @Transactional
    public void changePassword(JwtPrincipal principal, PasswordChangeRequest request) {
        UserEntity user = currentUser(principal);
        String currentPassword = request.currentPassword();
        if (currentPassword == null || currentPassword.isBlank() || user.getPassword() == null
                || PasswordPolicy.exceedsBcryptLimit(currentPassword)
                || !encoder.matches(currentPassword, user.getPassword())) {
            throw new ApiException(ErrorCode.PASSWORD_MISMATCH);
        }
        if (encoder.matches(request.newPassword(), user.getPassword())) {
            throw new ApiException(ErrorCode.PASSWORD_UNCHANGED);
        }
        user.changePassword(encoder.encode(request.newPassword()));
        refreshTokens.deleteAllByUserId(user.getId());
    }

    @Transactional
    public void withdraw(JwtPrincipal principal) {
        UserEntity user = currentUser(principal);
        aiConsents.update(principal, false, null);
        user.withdraw();
        refreshTokens.deleteAllByUserId(user.getId());
    }

    private UserEntity currentUser(JwtPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ApiException(ErrorCode.AUTH_REQUIRED);
        }
        UserEntity user = users.findById(principal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS));
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            throw new ApiException(ErrorCode.USER_WITHDRAWN, "Withdrawn users cannot access user APIs.");
        }
        return user;
    }
}
