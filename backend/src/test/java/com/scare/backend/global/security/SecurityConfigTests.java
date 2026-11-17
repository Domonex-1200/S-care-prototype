package com.scare.backend.global.security;

import com.scare.backend.domain.user.Role;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Import(SecurityConfigTests.TestController.class)
class SecurityConfigTests {

    @Autowired private WebApplicationContext context;
    @Autowired private JwtTokenProvider provider;
    @Autowired private BCryptPasswordEncoder passwordEncoder;
    @Value("${jwt.secret}") private String base64Secret;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void publicPathsAllowAnonymousRequestsIncludingPostsWithoutCsrf() throws Exception {
        mvc.perform(post("/api/v1/auth/test")).andExpect(status().isOk());
        mvc.perform(get("/h2-console/test")).andExpect(status().isOk())
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"));
    }

    @Test
    void protectedPathsRequireValidAccessTokens() throws Exception {
        mvc.perform(get("/api/v1/security-test")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"))
                .andExpect(jsonPath("$.message").value("A valid access token is required."))
                .andExpect(jsonPath("$.timestamp").isString())
                .andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get("/api/v1/security-test").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_TOKEN"));
        mvc.perform(get("/api/v1/security-test").header("Authorization",
                        "Bearer " + provider.createRefreshToken(1L)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_TOKEN"));
        var result = mvc.perform(get("/api/v1/security-test").header("Authorization",
                        "Bearer " + provider.createAccessToken(1L, "user@example.com", Role.ROLE_USER)))
                .andExpect(status().isOk()).andExpect(content().string("1:ROLE_USER"))
                .andReturn();
        assertNull(result.getRequest().getSession(false));
        mvc.perform(get("/api/v1/security-test")).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredAccessAndRefreshTokensUseTheSameErrorContract() throws Exception {
        String access = expiredToken("ACCESS");
        String refresh = expiredToken("REFRESH");
        for (var request : new org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder[] {
                get("/api/v1/security-test").header("Authorization", "Bearer " + access),
                post("/api/v1/auth/reissue").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refresh + "\"}")}) {
            var result = mvc.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTH_TOKEN_EXPIRED"))
                    .andExpect(jsonPath("$.message").value("Token has expired."))
                    .andExpect(jsonPath("$.timestamp").isString())
                    .andExpect(jsonPath("$.length()").value(3)).andReturn();
            String timestamp = com.jayway.jsonpath.JsonPath.read(
                    result.getResponse().getContentAsString(), "$.timestamp");
            assertDoesNotThrow(() -> Instant.parse(timestamp));
        }
    }

    @Test
    void authenticatedRequestsToUnlistedPathsRemainForbidden() throws Exception {
        mvc.perform(get("/not-public").header("Authorization",
                        "Bearer " + provider.createAccessToken(1L, "user@example.com", Role.ROLE_USER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("Access is forbidden."))
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void swaggerUiAndOpenApiArePublicAndDescribeBearerAuthentication() throws Exception {
        mvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("S-care API 명세서"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat").value("JWT"))
                .andExpect(jsonPath("$.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security").isEmpty());
    }

    @Test
    void bcryptEncoderHashesPasswords() {
        String encoded = passwordEncoder.encode("test-password");
        assertNotEquals("test-password", encoded);
        assertTrue(passwordEncoder.matches("test-password", encoded));
    }

    private String expiredToken(String type) {
        return Jwts.builder().subject("1").id(UUID.randomUUID().toString())
                .claim("userId", 1L).claim("email", "user@example.com")
                .claim("role", "ROLE_USER").claim("tokenType", type)
                .issuedAt(Date.from(Instant.now().minusSeconds(120)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(new SecretKeySpec(Decoders.BASE64.decode(base64Secret), "HmacSHA256"), Jwts.SIG.HS256)
                .compact();
    }

    @RestController
    static class TestController {
        @PostMapping("/api/v1/auth/test")
        String auth() {
            return "ok";
        }

        @GetMapping("/h2-console/test")
        String console() {
            return "ok";
        }

        @GetMapping("/api/v1/security-test")
        String protectedEndpoint(@AuthenticationPrincipal JwtPrincipal principal) {
            return principal.userId() + ":" + principal.role().name();
        }
    }
}
