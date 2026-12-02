package com.scare.backend.domain.auth;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.scare.backend.domain.auth.mail.EmailVerificationTransactions;
import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class GoogleIdentityVerifier {
    record Identity(String subject, String email, boolean authoritativeEmail) {}

    private final GoogleIdTokenVerifier verifier;

    public GoogleIdentityVerifier(@Value("${scare.google.client-id:}") String clientId) {
        verifier = clientId.isBlank() ? null : new GoogleIdTokenVerifier.Builder(
                new NetHttpTransport.Builder().build(), GsonFactory.getDefaultInstance())
                .setAudience(List.of(clientId.trim()))
                .setAcceptableTimeSkewSeconds(30)
                .build();
    }

    Identity verify(String rawToken) {
        if (verifier == null) throw new ApiException(ErrorCode.GOOGLE_LOGIN_UNAVAILABLE);
        try {
            var token = verifier.verify(rawToken);
            if (token == null) throw invalid();
            var payload = token.getPayload();
            var subject = payload.getSubject();
            var rawEmail = payload.getEmail();
            if (subject == null || subject.isBlank() || subject.length() > 255 || rawEmail == null
                    || rawEmail.isBlank() || rawEmail.length() > 255 || !Boolean.TRUE.equals(payload.getEmailVerified())) {
                throw invalid();
            }
            var email = EmailVerificationTransactions.normalize(rawEmail);
            var domain = payload.getHostedDomain();
            return new Identity(subject, email, email.endsWith("@gmail.com") || domain != null && !domain.isBlank());
        } catch (IOException | GeneralSecurityException ex) {
            throw new ApiException(ErrorCode.GOOGLE_LOGIN_UNAVAILABLE);
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private ApiException invalid() { return new ApiException(ErrorCode.AUTH_INVALID_TOKEN); }
}
