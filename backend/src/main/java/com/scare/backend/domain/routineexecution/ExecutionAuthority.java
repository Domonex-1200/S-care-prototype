package com.scare.backend.domain.routineexecution;

import com.scare.backend.global.error.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.http.HttpStatus;

final class ExecutionAuthority {
    private ExecutionAuthority() {}
    static String hash(String key) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{43}")) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        byte[] bytes;
        try { bytes = Base64.getUrlDecoder().decode(key); }
        catch (IllegalArgumentException e) { throw new ApiException(ErrorCode.VALIDATION_ERROR); }
        if (bytes.length != 32 || !Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(key))
            throw new ApiException(ErrorCode.VALIDATION_ERROR);
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    static void verify(RoutineExecutionEntity execution, String key, Long authorityVersion) {
        if (authorityVersion == null || authorityVersion < 1) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        String supplied = hash(key);
        if (execution.getAuthorityVersion() != authorityVersion)
            throw new ApiException(HttpStatus.CONFLICT, "EXECUTION_AUTHORITY_STALE", "Execution authority has changed.");
        if (!MessageDigest.isEqual(execution.getAuthorityKeyHash().getBytes(StandardCharsets.US_ASCII),
                supplied.getBytes(StandardCharsets.US_ASCII)))
            throw new ApiException(HttpStatus.FORBIDDEN, "EXECUTION_AUTHORITY_REQUIRED", "Execution credential is required.");
    }
}
