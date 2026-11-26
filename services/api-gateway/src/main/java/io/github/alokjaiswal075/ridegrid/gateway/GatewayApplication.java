package io.github.alokjaiswal075.ridegrid.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * api-gateway: the only service published on the host. It routes /api/** to the owning service, and (from the next
 * steps) checks tokens, hides /internal/**, rate-limits callers and stamps every request with an id.
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
