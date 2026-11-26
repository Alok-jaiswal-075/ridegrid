package io.github.alokjaiswal075.ridegrid.identity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * identity-service: registers riders and drivers, checks passwords, and signs the access tokens every other
 * service trusts. It also publishes the public half of its signing key as a JWK set.
 */
@SpringBootApplication
public class IdentityApplication {

    public static void main(String[] args) {
        SpringApplication.run(IdentityApplication.class, args);
    }
}
