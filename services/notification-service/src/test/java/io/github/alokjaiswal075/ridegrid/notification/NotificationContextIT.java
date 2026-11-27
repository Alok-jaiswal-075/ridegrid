package io.github.alokjaiswal075.ridegrid.notification;

import io.github.alokjaiswal075.ridegrid.messaging.EventCodec;
import io.github.alokjaiswal075.ridegrid.messaging.inbox.InboxHandler;
import io.github.alokjaiswal075.ridegrid.messaging.outbox.OutboxPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** The service starts with Kafka and the event codec, and without any database parts. */
class NotificationContextIT extends NotificationIntegrationTest {

    @Autowired
    ApplicationContext context;

    @LocalServerPort
    int port;

    @Test
    void itRunsWithoutADatabase() {
        assertThat(context.getBeansOfType(DataSource.class)).isEmpty();
        assertThat(context.getBeansOfType(OutboxPublisher.class)).isEmpty();
        assertThat(context.getBeansOfType(InboxHandler.class)).isEmpty();
        assertThat(context.getBean(EventCodec.class)).isNotNull();
    }

    @Test
    void healthIsUp() throws Exception {
        HttpResponse<String> health = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("UP");
    }
}
