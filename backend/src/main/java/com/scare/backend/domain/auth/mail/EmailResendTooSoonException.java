package com.scare.backend.domain.auth.mail;

import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import java.time.Duration;

public class EmailResendTooSoonException extends ApiException {
    private final long retryAfterSeconds;

    public EmailResendTooSoonException(Duration remaining) {
        super(ErrorCode.EMAIL_RESEND_TOO_SOON);
        long seconds = remaining.getSeconds();
        retryAfterSeconds = Math.max(1, remaining.getNano() == 0 ? seconds : seconds + 1);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
