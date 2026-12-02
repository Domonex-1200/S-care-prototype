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
    private final BodyMeasurementRepository bodyMeasurements;
    private final MealDiaryRepository mealDiaries;
    private final ProfilePhotoRepository profilePhotos;

    public UserService(UserRepository users, RefreshTokenRepository refreshTokens, BCryptPasswordEncoder encoder,
                       com.scare.backend.domain.posefeedback.AiConsentService aiConsents,
                       BodyMeasurementRepository bodyMeasurements, MealDiaryRepository mealDiaries,
                       ProfilePhotoRepository profilePhotos) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.aiConsents = aiConsents;
        this.bodyMeasurements = bodyMeasurements;
        this.mealDiaries = mealDiaries;
        this.profilePhotos = profilePhotos;
    }

    public UserProfileResponse getMe(JwtPrincipal principal) {
        return UserProfileResponse.from(currentUser(principal));
    }

    java.util.Optional<String> getProfilePhoto(JwtPrincipal principal) {
        return profilePhotos.findById(currentUser(principal).getId()).map(ProfilePhoto::imageBase64);
    }

    @Transactional
    void saveProfilePhoto(JwtPrincipal principal, String imageBase64) {
        profilePhotos.save(new ProfilePhoto(currentUserForWrite(principal).getId(), imageBase64));
    }

    @Transactional
    void removeProfilePhoto(JwtPrincipal principal) {
        profilePhotos.deleteById(currentUserForWrite(principal).getId());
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
        UserEntity user = currentUserForWrite(principal);
        aiConsents.update(principal, false, null);
        bodyMeasurements.deleteAllForUser(user.getId());
        mealDiaries.deleteById(user.getId());
        profilePhotos.deleteById(user.getId());
        user.withdraw();
        refreshTokens.deleteAllByUserId(user.getId());
    }

    UserEntity currentUser(JwtPrincipal principal) {
        return checkActive(users.findById(requireId(principal)));
    }

    UserEntity currentUserForWrite(JwtPrincipal principal) {
        return checkActive(users.findForWrite(requireId(principal)));
    }

    private static long requireId(JwtPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new ApiException(ErrorCode.AUTH_REQUIRED);
        }
        return principal.userId();
    }

    private static UserEntity checkActive(java.util.Optional<UserEntity> found) {
        UserEntity user = found.orElseThrow(() -> new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS));
        if (user.getStatus() == UserStatus.WITHDRAWN) {
            throw new ApiException(ErrorCode.USER_WITHDRAWN, "Withdrawn users cannot access user APIs.");
        }
        return user;
    }
}
