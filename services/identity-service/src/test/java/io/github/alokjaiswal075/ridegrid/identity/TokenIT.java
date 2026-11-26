package io.github.alokjaiswal075.ridegrid.identity;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import io.github.alokjaiswal075.ridegrid.identity.app.Registration;
import io.github.alokjaiswal075.ridegrid.identity.infra.UserRepository;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridJwt;
import io.github.alokjaiswal075.ridegrid.web.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Log in, then check the token the way any other service would: with the key published at the JWKS endpoint.
 */
@AutoConfigureMockMvc
class TokenIT extends IdentityIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.shared();

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    Registration registration;

    private UUID userId;

    @BeforeEach
    void registerADriver() {
        users.deleteAll();
        userId = registration.register("kiran@example.com", "open sesame", "Kiran", Role.DRIVER);
    }

    @Test
    void theIssuedTokenVerifiesWithThePublishedKey() throws Exception {
        String body = token("Kiran@Example.com", "open sesame")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andReturn().getResponse().getContentAsString();
        String accessToken = JSON.readTree(body).get("accessToken").asString();

        String jwks = mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=300, public"))
                .andReturn().getResponse().getContentAsString();
        JWKSet published = JWKSet.parse(jwks);
        String kid = SignedJWT.parse(accessToken).getHeader().getKeyID();
        RSAKey key = (RSAKey) published.getKeyByKeyId(kid);
        assertThat(key).as("the token names a published key").isNotNull();

        Jwt jwt = RideGridJwt.decoderFromPublicKey(key.toRSAPublicKey(), "ridegrid-identity").decode(accessToken);

        assertThat(jwt.getSubject()).isEqualTo(userId.toString());
        assertThat(jwt.getClaimAsString("role")).isEqualTo("DRIVER");
        assertThat(jwt.getClaimAsString("name")).isEqualTo("Kiran");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("ridegrid-identity");
        assertThat(jwt.getId()).isNotBlank();
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void theJwkSetPublishesNoPrivateKeyMaterial() throws Exception {
        String jwks = mvc.perform(get("/.well-known/jwks.json")).andReturn().getResponse().getContentAsString();

        JWK key = JWKSet.parse(jwks).getKeys().getFirst();
        assertThat(key.isPrivate()).isFalse();
        JsonNode raw = JSON.readTree(jwks).get("keys").get(0);
        assertThat(raw.has("d")).isFalse();
        assertThat(raw.get("kty").asString()).isEqualTo("RSA");
        assertThat(raw.get("alg").asString()).isEqualTo("RS256");
        assertThat(raw.get("use").asString()).isEqualTo("sig");
    }

    @Test
    void aWrongPasswordAndAnUnknownEmailGetTheSameAnswer() throws Exception {
        String wrongPassword = token("kiran@example.com", "guess")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"))
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = token("nobody@example.com", "guess")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"))
                .andReturn().getResponse().getContentAsString();

        assertThat(JSON.readTree(unknownEmail).get("detail")).isEqualTo(JSON.readTree(wrongPassword).get("detail"));
    }

    private ResultActions token(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }
}
