package com.scare.backend.domain.auth;
import com.scare.backend.domain.auth.dto.*;
import com.scare.backend.domain.user.dto.UserProfileResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService service;
    public AuthController(AuthService service) { this.service = service; }
    @PostMapping("/email/send-code")
    public ResponseEntity<Void> sendCode(@Valid @RequestBody EmailSendCodeRequest request) {
        service.sendCode(request);
        var policy = service.verificationPolicy();
        return ResponseEntity.noContent()
                .header("X-Code-Lifetime-Seconds", Long.toString(policy.codeLifetime().toSeconds()))
                .header("X-Resend-Cooldown-Seconds", Long.toString(policy.resendCooldown().toSeconds()))
                .build();
    }
    @PostMapping("/email/verify-code")
    public EmailVerifyCodeResponse verifyCode(@Valid @RequestBody EmailVerifyCodeRequest request) {
        return service.verifyCode(request);
    }
    @PostMapping("/signup")
    public ResponseEntity<UserProfileResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.signup(request));
    }
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return service.login(request);
    }
    @PostMapping("/reissue")
    public TokenResponse reissue(@Valid @RequestBody RefreshTokenRequest request) {
        return service.reissue(request);
    }
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequest request) {
        service.logout(request);
        return ResponseEntity.noContent().build();
    }
}
