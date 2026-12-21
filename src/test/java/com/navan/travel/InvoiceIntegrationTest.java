package com.navan.travel;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class InvoiceIntegrationTest extends ApiTest {
    @Test
    void postRejectsUnknownFieldsBeforeSaving() {
        String id = create(seed("flight"));
        expect(400, "POST", "/invoices", Map.of("transaction_id", id, "unexpected", true));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoices", Integer.class)).isZero();
    }

    @Test
    void tripMatchesExpectedFixtureInRequestOrder() throws IOException {
        var expected = mapper.readTree(FIXTURES.resolve("expected-invoice.json").toFile());
        var keys = List.of("flight", "hotel", "rail", "trip_fee", "agent_call_fee");
        var ids = keys.stream().map(key -> create(seed(key))).toList();
        var created = expect(201, "POST", "/invoices", Map.of("transaction_ids", ids));
        var invoice = get("/invoices/" + created.get("id").asText());
        assertThat(invoice).isEqualTo(created);
        assertThat(invoice.get("currency")).isEqualTo(expected.get("currency"));
        assertThat(invoice.get("grand_total")).isEqualTo(expected.at("/totals/grand_total"));
        assertThat(invoice.get("tax_rollup")).isEqualTo(expected.get("tax_rollup_example"));
        assertThat(invoice.get("fee_rollup")).isEqualTo(expected.get("fee_rollup_example"));
        assertThat(invoice.get("lines")).hasSize(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            var line = invoice.get("lines").get(i);
            var key = keys.get(i);
            assertThat(line.get("transaction_id").asText()).isEqualTo(ids.get(i));
            assertThat(line.get("total")).isEqualTo(expected.get("totals").get(key));
            seed(key).properties().forEach(e -> assertThat(line.get(e.getKey())).isEqualTo(e.getValue()));
        }
    }

    @Test
    void snapshotSurvivesDirectChangesToStoredSource() {
        String id = create(seed("flight"));
        String path = "/invoices/" + invoice(id);
        var before = get(path);
        // Bypass the HTTP billing guard to independently prove snapshot isolation.
        var source = UUID.fromString(id);
        jdbc.update("UPDATE transactions SET total = 999, metadata = '{}'::jsonb WHERE id = ?", source);
        jdbc.update("DELETE FROM transaction_tax_lines WHERE transaction_id = ?", source);
        jdbc.update("DELETE FROM transaction_fee_lines WHERE transaction_id = ?", source);
        assertThat(get("/transactions/" + id).get("total").intValue()).isEqualTo(999);
        var after = get(path);
        assertThat(after).isEqualTo(before);
        assertThat(after.at("/lines/0/total").decimalValue()).isEqualByComparingTo("220.00");
    }

    @Test
    void membershipBlocksChangesUntilLastInvoiceIsDeleted() {
        String id = create(seed("flight"));
        String sourcePath = "/transactions/" + id;
        String first = "/invoices/" + invoice(id);
        String second = "/invoices/" + invoice(id);
        var before = get(first);
        expect(409, "PATCH", sourcePath, Map.of("total", 999));
        expect(409, "DELETE", sourcePath, null);
        assertThat(get(first)).isEqualTo(before);
        assertThat(get(sourcePath).get("total").intValue()).isEqualTo(220);
        expect(204, "DELETE", first, null);
        expect(404, "GET", first, null);
        expect(409, "PATCH", sourcePath, Map.of("total", 999));
        expect(204, "DELETE", second, null);
        assertThat(get(sourcePath).get("total").intValue()).isEqualTo(220);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice_lines", Integer.class)).isZero();
        expect(200, "PATCH", sourcePath, Map.of("total", 999));
    }

    @Test
    void replacementUsesCurrentStoredValuesAndReleasesOldMembership() {
        String flight = create(seed("flight"));
        String rail = create(seed("rail"));
        String path = "/invoices/" + invoice(flight);
        expect(200, "PATCH", "/transactions/" + rail, Map.of("total", 100));
        var replaced = expect(200, "PATCH", path, Map.of("transaction_id", rail));
        assertThat(get(path)).isEqualTo(replaced);
        assertThat(replaced.at("/lines/0/transaction_id").asText()).isEqualTo(rail);
        assertThat(replaced.get("grand_total").decimalValue()).isEqualByComparingTo("100");
        assertThat(replaced.get("tax_rollup")).isEmpty();
        expect(204, "DELETE", "/transactions/" + flight, null);
        expect(409, "DELETE", "/transactions/" + rail, null);
    }

    @Test
    void failedCreatesAndReplacementsLeaveExistingInvoiceIntact() {
        String eur = create(seed("hotel"));
        String usd = create(seed("rail").put("currency", "USD"));
        String path = "/invoices/" + invoice(eur);
        var before = get(path);
        for (String method : List.of("POST", "PATCH")) {
            String target = method.equals("POST") ? "/invoices" : path;
            expect(409, method, target, Map.of("transaction_ids", List.of(eur, usd)));
            expect(409, method, target, Map.of("transaction_ids", List.of(eur, eur)));
            expect(404, method, target, Map.of("transaction_ids", List.of(eur, UUID.randomUUID())));
            expect(400, method, target, Map.of("transaction_ids", List.of()));
            expect(400, method, target, Map.of("transaction_id", eur, "transaction_ids", List.of(usd)));
            expect(400, method, target, Map.of("transaction_ids",
                    IntStream.range(0, 101).mapToObj(i -> UUID.randomUUID()).toList()));
            assertThat(get(path)).isEqualTo(before);
        }
        assertThat(get("/invoices").get("items")).hasSize(1);
        expect(404, "PATCH", "/invoices/" + UUID.randomUUID(), Map.of("transaction_id", eur));
        expect(404, "DELETE", "/invoices/" + UUID.randomUUID(), null);
    }
}
