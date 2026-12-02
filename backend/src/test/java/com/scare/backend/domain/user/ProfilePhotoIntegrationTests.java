package com.scare.backend.domain.user;

import com.scare.backend.global.security.JwtTokenProvider;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class ProfilePhotoIntegrationTests {
    private static final String PATH = "/api/v1/users/me/profile-photo";
    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository users;
    @Autowired private ProfilePhotoRepository photos;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private JsonMapper json;

    @Test
    void authenticatedDevicesShareOnePhotoAndWithdrawalDeletesIt() throws Exception {
        var mvc = mvc();
        var member = member();
        String firstDevice = bearer(member);
        String secondDevice = bearer(member);
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", firstDevice)).andExpect(status().isNoContent());
        save(mvc, firstDevice, jpeg(512, Color.RED)).andExpect(status().isNoContent());
        String initial = mvc.perform(get(PATH).header("Authorization", secondDevice))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.imageBase64").isNotEmpty()).andReturn().getResponse().getContentAsString();
        mvc.perform(get(PATH).header("Authorization", bearer(member()))).andExpect(status().isNoContent());
        save(mvc, secondDevice, jpeg(512, Color.BLUE)).andExpect(status().isNoContent());
        String updated = mvc.perform(get(PATH).header("Authorization", firstDevice)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertNotEquals(initial, updated);
        mvc.perform(delete(PATH).header("Authorization", firstDevice)).andExpect(status().isNoContent());
        mvc.perform(delete(PATH).header("Authorization", firstDevice)).andExpect(status().isNoContent());
        mvc.perform(get(PATH).header("Authorization", secondDevice)).andExpect(status().isNoContent());
        save(mvc, firstDevice, jpeg(64, Color.GREEN)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/users/me").header("Authorization", firstDevice)).andExpect(status().isNoContent());
        assertFalse(photos.existsById(member.getId()));
    }

    @Test
    void enforcesDimensionsByteLimitAndActualImageType() throws Exception {
        var mvc = mvc();
        var member = member();
        String token = bearer(member);
        save(mvc, token, jpeg(513, Color.RED)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFILE_PHOTO_DIMENSIONS"));
        save(mvc, token, new byte[512 * 1024 + 1]).andExpect(status().is(413));
        save(mvc, token, new byte[]{1, 2, 3}).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROFILE_PHOTO_INVALID"));
        assertFalse(photos.existsById(member.getId()));
    }

    private MockMvc mvc() {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private org.springframework.test.web.servlet.ResultActions save(MockMvc mvc, String token, byte[] image) throws Exception {
        var payload = new ProfilePhotoController.Payload(Base64.getEncoder().encodeToString(image));
        return mvc.perform(put(PATH).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(payload)));
    }

    private static byte[] jpeg(int width, Color color) throws Exception {
        var photo = new BufferedImage(width, 64, BufferedImage.TYPE_INT_RGB);
        var graphics = photo.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, width, 64);
        } finally {
            graphics.dispose();
        }
        var output = new ByteArrayOutputStream();
        ImageIO.write(photo, "JPEG", output);
        return output.toByteArray();
    }

    private UserEntity member() {
        var user = new UserEntity(UUID.randomUUID() + "@example.test", "unused");
        user.verifyEmail();
        return users.save(user);
    }

    private String bearer(UserEntity user) {
        return "Bearer " + tokens.createAccessToken(user.getId(), user.getEmail(), user.getRole());
    }
}
