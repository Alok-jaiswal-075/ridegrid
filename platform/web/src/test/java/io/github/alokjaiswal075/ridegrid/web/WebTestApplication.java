package io.github.alokjaiswal075.ridegrid.web;

import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import io.github.alokjaiswal075.ridegrid.web.security.Caller;
import io.github.alokjaiswal075.ridegrid.web.security.RideGridJwt;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** A minimal app that exercises the shared web defaults the way a real service would. */
@SpringBootApplication
public class WebTestApplication {

    public record SignUp(@NotBlank @Email String email, @Size(min = 8, max = 72) String password) {
    }

    /** Replaces the JWKS-based decoder, the same way identity-service will: from a public key it holds. */
    @Bean
    JwtDecoder jwtDecoder() {
        return RideGridJwt.decoderFromPublicKey(TestTokens.publicKey(), TestTokens.ISSUER);
    }

    @RestController
    static class SecuredController {

        @GetMapping("/secure/me")
        Caller me(Caller caller) {
            return caller;
        }

        @GetMapping("/secure/admin")
        @PreAuthorize("hasRole('ADMIN')")
        Map<String, String> adminOnly() {
            return Map.of("ok", "admin");
        }

        @GetMapping("/public/ping")
        Map<String, String> ping() {
            return Map.of("ok", "pong");
        }

        @GetMapping("/internal/ping")
        Map<String, String> internalPing(Authentication authentication) {
            return Map.of("caller", authentication.getName());
        }

        @GetMapping("/stream")
        Map<String, String> stream(Caller caller) {
            return Map.of("userId", caller.userId().toString());
        }
    }

    @RestController
    static class TestController {

        @GetMapping("/test/conflict")
        void conflict() {
            throw ApiException.conflict("EMAIL_TAKEN", "That email is already registered");
        }

        @PostMapping("/test/sign-ups")
        Map<String, String> signUp(@Valid @RequestBody SignUp body) {
            return Map.of("email", body.email());
        }

        @GetMapping("/test/pages")
        Map<String, Integer> page(@RequestParam @Max(100) int size) {
            return Map.of("size", size);
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new IllegalStateException("connection string with a password in it");
        }

        @GetMapping("/test/request-id")
        Map<String, String> requestId() {
            return Map.of("requestId", MDC.get("requestId"));
        }
    }
}
