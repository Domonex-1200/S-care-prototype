package com.scare.backend.domain.user;

import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.security.JwtPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1/users/me/profile-photo")
class ProfilePhotoController {
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_EDGE = 512;
    private static final int MAX_JSON_BYTES = ((MAX_BYTES + 2) / 3) * 4 + 128;
    private final UserService users;
    private final JsonMapper json;

    ProfilePhotoController(UserService users, JsonMapper json) {
        this.users = users;
        this.json = json;
    }

    record Payload(String imageBase64) {}

    @GetMapping
    ResponseEntity<Payload> get(@AuthenticationPrincipal JwtPrincipal principal) {
        return users.getProfilePhoto(principal)
                .map(photo -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Payload(photo)))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> save(@AuthenticationPrincipal JwtPrincipal principal, HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > MAX_JSON_BYTES) throw tooLarge();
        byte[] body = request.getInputStream().readNBytes(MAX_JSON_BYTES + 1);
        if (body.length > MAX_JSON_BYTES) throw tooLarge();
        final byte[] bytes;
        try {
            var payload = json.readValue(body, Payload.class);
            if (payload == null || payload.imageBase64() == null) throw invalid();
            bytes = Base64.getDecoder().decode(payload.imageBase64());
        } catch (IllegalArgumentException | JacksonException failure) {
            throw invalid();
        }
        if (bytes.length > MAX_BYTES) throw tooLarge();
        users.saveProfilePhoto(principal, normalizeJpeg(bytes));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    ResponseEntity<Void> remove(@AuthenticationPrincipal JwtPrincipal principal) {
        users.removeProfilePhoto(principal);
        return ResponseEntity.noContent().build();
    }

    private static String normalizeJpeg(byte[] bytes) {
        var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes));
             var output = new ByteArrayOutputStream()) {
            reader.setInput(input, true, true);
            if (Math.max(reader.getWidth(0), reader.getHeight(0)) > MAX_EDGE) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "PROFILE_PHOTO_DIMENSIONS", "Image cannot exceed 512 pixels on either side.");
            }
            if (!ImageIO.write(reader.read(0), "JPEG", output)) throw invalid();
            if (output.size() > MAX_BYTES) throw tooLarge();
            return Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (IOException | IllegalArgumentException failure) {
            throw invalid();
        } finally {
            reader.dispose();
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "PROFILE_PHOTO_INVALID", "A valid JPEG photo is required.");
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "PROFILE_PHOTO_TOO_LARGE", "Photo exceeds 512 KiB.");
    }
}
