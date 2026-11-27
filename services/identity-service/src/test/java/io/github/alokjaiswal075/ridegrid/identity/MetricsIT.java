package io.github.alokjaiswal075.ridegrid.identity;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prometheus can scrape a service without a token (the platform's security leaves the endpoint open; the gateway
 * never routes /actuator), and every series names its service.
 */
@AutoConfigureMockMvc
class MetricsIT extends IdentityIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void theScrapeEndpointIsOpenAndTagsEverySeriesWithTheService() throws Exception {
        mvc.perform(post("/api/auth/token").contentType("application/json").content("{}"));

        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("application=\"identity-service\"")))
                .andExpect(content().string(containsString("http_server_requests_seconds_bucket")));
    }
}
