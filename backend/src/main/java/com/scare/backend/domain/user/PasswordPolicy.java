package com.scare.backend.domain.user;

import java.nio.charset.StandardCharsets;

public final class PasswordPolicy {
    public static final int MIN_NEW_PASSWORD_LENGTH = 8;
    public static final int MAX_NEW_PASSWORD_LENGTH = 20;
    public static final String NEW_PASSWORD_PATTERN =
            "^(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9])(?=.*[^a-zA-Z0-9])[!-~]{8,20}$";
    public static final String NEW_PASSWORD_MESSAGE =
            "비밀번호는 8~20자의 영문 대소문자, 숫자, 특수문자를 포함해야 합니다.";
    private static final int MAX_BCRYPT_BYTES = 72;
    private static final java.util.regex.Pattern SIGNUP_PATTERN =
            java.util.regex.Pattern.compile("^(?=.*[A-Z])(?=.*[0-9])(?=.*[^a-zA-Z0-9])[!-~]{6,72}$");

    public static final String SIGNUP_MESSAGE = "비밀번호는 6자 이상이며 영문 대문자, 숫자, 특수문자를 포함해야 합니다.";

    public static boolean validForSignup(String password) {
        return password != null && SIGNUP_PATTERN.matcher(password).matches();
    }

    private PasswordPolicy() {
    }

    /** BCrypt limits UTF-8 bytes, independently of the new-password character policy. */
    public static boolean exceedsBcryptLimit(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES;
    }
}
