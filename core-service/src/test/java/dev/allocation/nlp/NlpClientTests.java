package dev.allocation.nlp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import dev.allocation.common.ApiException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

/** Pins the JSON and error handling agreed with the Python service. */
class NlpClientTests {

    HttpServer server;
    NlpClient client;
    String received;
    int status = 200;
    String answer;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            received = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = new NlpClient(new NlpClient.Settings("http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(5)), RestClient.builder());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void readsAndWritesTheSharedFieldNames() {
        answer = """
                {"model":"m","teams":[{"studentIds":[1,2],"keywords":["soil"],"cohesion":0.5,
                 "skillDiversity":1.0}]}""";
        var result = client.group(new Nlp.GroupRequest(
                List.of(new Nlp.StudentIn(1, "soil", List.of("java"))), 2, 0.15));
        assertThat(received).contains("\"teamSize\":2", "\"skillWeight\":0.15", "\"interests\":\"soil\"");
        assertThat(result.teams().getFirst().studentIds()).containsExactly(1L, 2L);
    }

    @Test
    void passesOnWhyNoAssignmentExists() {
        status = 409;
        answer = "{\"detail\":\"3 teams need a supervisor but only 2 places exist\"}";
        assertThatThrownBy(this::match).isInstanceOf(ApiException.class)
                .hasMessage("3 teams need a supervisor but only 2 places exist");
    }

    @Test
    void hidesInternalErrors() {
        status = 500;
        answer = "{\"detail\":\"stack trace\"}";
        assertThatThrownBy(this::match).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
            assertThat(e).hasMessageNotContaining("stack trace");
        });
    }

    private void match() {
        client.match(new Nlp.MatchRequest(List.of(), List.of(), List.of(), false, List.of(), List.of()));
    }
}
