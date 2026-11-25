package io.github.alokjaiswal075.ridegrid.web;

import io.github.alokjaiswal075.ridegrid.web.error.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.SpringBootApplication;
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
