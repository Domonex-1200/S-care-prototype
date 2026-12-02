package com.scare.backend.domain.auth;

import com.scare.backend.domain.auth.dto.GoogleSignInRequest;
import com.scare.backend.domain.auth.dto.TokenResponse;
import com.scare.backend.domain.user.dto.UserProfileResponse;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import com.scare.backend.global.security.JwtPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class GoogleAuthenticationController {
    private final GoogleIdentityVerifier verifier;
    private final AuthService auth;

    public GoogleAuthenticationController(GoogleIdentityVerifier verifier, AuthService auth) {
        this.verifier = verifier;
        this.auth = auth;
    }

    @PostMapping("/api/v1/auth/google")
    public TokenResponse login(@Valid @RequestBody GoogleSignInRequest request) {
        return auth.googleLogin(verifier.verify(request.idToken()));
    }

    @PostMapping("/api/v1/users/me/google")
    public UserProfileResponse link(@AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody GoogleSignInRequest request) {
        if (principal == null) throw new ApiException(ErrorCode.AUTH_REQUIRED);
        return auth.linkGoogle(principal.userId(), verifier.verify(request.idToken()));
    }
}
