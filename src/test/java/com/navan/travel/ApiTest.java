package com.navan.travel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class ApiTest {
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-bookworm");
    static final HttpClient CLIENT = HttpClient.newHttpClient();
    static final Path FIXTURES = Path.of("fixtures", "task-b");

    static final String READER = randomToken();
    static final String WRITER = randomToken();

    static String randomToken() {
        return HexFormat.of().formatHex(new SecureRandom().generateSeed(32));
    }

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        DB.start();
        registry.add("API_READ_TOKEN", () -> READER);
        registry.add("API_WRITE_TOKEN", () -> WRITER);
        registry.add("spring.datasource.url", DB::getJdbcUrl);
        registry.add("spring.datasource.username", DB::getUsername);
        registry.add("spring.datasource.password", DB::getPassword);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    JsonNode seeds;

    @BeforeEach
    void reset() throws IOException {
        jdbc.execute("TRUNCATE invoices, transactions CASCADE");
        seeds = mapper.readTree(FIXTURES.resolve("seed-payloads.json").toFile());
    }

    ObjectNode seed(String key) {
        return (ObjectNode) seeds.get(key).deepCopy();
    }

    record Result(int status, JsonNode body) {}

    Result send(String method, String path, Object body) {
        return sendAs(WRITER, method, path, body);
    }

    Result sendAs(String token, String method, String path, Object body) {
        try {
            var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body));
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                    .method(method, publisher);
            if (token != null) request.header("Authorization", "Bearer " + token);
            var response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Result(response.statusCode(), mapper.readTree(response.body()));
        } catch (IOException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    JsonNode expect(int status, String method, String path, Object body) {
        var result = send(method, path, body);
        assertThat(result.status()).as("%s %s returned %s", method, path, result.body()).isEqualTo(status);
        return result.body();
    }

    JsonNode get(String path) {
        return expect(200, "GET", path, null);
    }

    String create(Object body) {
        return expect(201, "POST", "/transactions", body).get("id").asText();
    }

    String invoice(String id) {
        return expect(201, "POST", "/invoices", Map.of("transaction_id", id)).get("id").asText();
    }
}
