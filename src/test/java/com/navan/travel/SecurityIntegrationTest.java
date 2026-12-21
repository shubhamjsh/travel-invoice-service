package com.navan.travel;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityIntegrationTest extends ApiTest {
    @Test
    void readinessIsPublicAndRecordsRequireValidCredentials() {
        assertThat(sendAs(null, "GET", "/health", null).status()).isEqualTo(200);
        for (String path : List.of("/transactions", "/invoices")) {
            assertThat(sendAs(null, "GET", path, null).status()).isEqualTo(401);
            assertThat(sendAs(randomToken(), "GET", path, null).status()).isEqualTo(401);
            assertThat(sendAs(READER, "GET", path, null).status()).isEqualTo(200);
            for (String method : List.of("POST", "PATCH", "DELETE")) {
                String target = method.equals("POST") ? path : path + "/" + UUID.randomUUID();
                assertThat(sendAs(null, method, target, null).status()).isEqualTo(401);
                assertThat(sendAs(READER, method, target, null).status()).isEqualTo(403);
            }
        }
    }

    @Test
    void readerCanRetrieveRecordsCreatedByWriter() {
        String id = create(seed("flight"));
        String bill = invoice(id);
        for (String path : List.of("/transactions/" + id, "/invoices/" + bill)) {
            assertThat(sendAs(null, "GET", path, null).status()).isEqualTo(401);
            assertThat(sendAs(READER, "GET", path, null).status()).isEqualTo(200);
        }
    }
}
