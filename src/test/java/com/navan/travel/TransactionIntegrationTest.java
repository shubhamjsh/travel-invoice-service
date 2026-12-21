package com.navan.travel;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionIntegrationTest extends ApiTest {
    @Test
    void postRejectsUnknownFieldsBeforeSaving() {
        var payload = seed("flight").put("unexpected", true);
        expect(400, "POST", "/transactions", payload);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Integer.class)).isZero();
    }

    @Test
    void seedRecordsRoundTripIncludingNestedAndOptionalFields() {
        for (String key : List.of("flight", "hotel", "rail", "trip_fee", "agent_call_fee")) {
            var payload = seed(key);
            payload.withObject("/metadata").put("extension", "preserve me");
            String id = create(payload);
            var saved = get("/transactions/" + id);
            assertThat(saved.get("id").asText()).isEqualTo(id);
            payload.properties().forEach(e -> assertThat(saved.get(e.getKey())).isEqualTo(e.getValue()));
        }
    }

    private JsonNode duplicateFlightRequest() {
        // The fixture's comment is an instruction for the reader, outside the API contract.
        return seed("duplicate_flight").without("comment");
    }

    @Test
    void duplicateWinsOverEmptyCouponsAndReturnsOriginalId() {
        var flight = seed("flight");
        String id = create(flight);
        for (var payload : List.of(flight, duplicateFlightRequest())) {
            var duplicate = expect(409, "POST", "/transactions", payload);
            assertThat(duplicate.get("id").asText()).isEqualTo(id);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Integer.class)).isEqualTo(1);
        assertThat(get("/transactions/" + id).get("metadata")).isEqualTo(flight.get("metadata"));
    }

    @Test
    void invalidRequestsLeaveNoHeaderOrChildren() {
        var unknown = seed("trip_fee");
        unknown.withObject("/metadata").put("fee_kind", "other");
        var missingAddress = seed("hotel");
        missingAddress.withObject("/metadata/address").remove("city");
        var brokenFlight = seed("flight");
        brokenFlight.withArray("/fee_lines").addObject().put("name", "extra").put("amount", 1.001);
        for (var payload : List.of(unknown, missingAddress, brokenFlight, duplicateFlightRequest(),
                seed("hotel").put("type", "flight"), seed("flight").put("type", "other"),
                seed("rail").put("total", 4.123), seed("trip_fee").putNull("tax_lines"))) {
            expect(400, "POST", "/transactions", payload);
        }
        for (String table : List.of("transactions", "transaction_tax_lines", "transaction_fee_lines")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class)).isZero();
        }
        create(seed("flight"));
    }

    @Test
    void identifiersAndTimestampsRequireStringsIncludingInMetadata() {
        var flight = seed("flight");
        flight.withObject("/metadata/coupons/0").put("departure", 123);
        var hotel = seed("hotel");
        hotel.withObject("/metadata").put("name", 42);
        for (var payload : List.of(flight, hotel, seed("rail").put("external_id", 3),
                seed("trip_fee").put("occurred_at", 123))) {
            expect(400, "POST", "/transactions", payload);
        }
        String id = create(seed("flight"));
        expect(400, "PATCH", "/transactions/" + id, Map.of("occurred_at", 123));
    }

    @Test
    void patchReplacesOnlySpecifiedFieldsAndDeletesCascade() {
        String path = "/transactions/" + create(seed("flight"));
        var patch = Map.of("total", 123, "tax_lines", List.of(), "occurred_at", "2026-03-11T06:30:00Z");
        expect(200, "PATCH", path, patch);
        var updated = get(path);
        assertThat(updated.get("total").decimalValue()).isEqualByComparingTo("123.00");
        assertThat(updated.get("tax_lines")).isEmpty();
        assertThat(updated.get("fee_lines")).isEqualTo(seed("flight").get("fee_lines"));
        assertThat(updated.get("occurred_at").asText()).isEqualTo(patch.get("occurred_at"));
        expect(400, "PATCH", path, Map.of("type", "rail"));
        expect(400, "PATCH", path, mapper.createObjectNode().putNull("total"));
        expect(400, "PATCH", path, Map.of("metadata", seed("rail").get("metadata")));
        assertThat(get(path)).isEqualTo(updated);
        expect(204, "DELETE", path, null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transaction_fee_lines", Integer.class)).isZero();
        expect(404, "GET", path, null);
        expect(404, "DELETE", path, null);
        expect(404, "PATCH", path, patch);
    }

    @Test
    void bothListsUseBoundedSummaryPagesWithStableTieBreaker() {
        for (int i = 0; i < 52; i++) {
            invoice(create(seed("rail").put("external_id", "rail-" + i)));
        }
        for (String table : List.of("transactions", "invoices")) {
            jdbc.update("UPDATE " + table + " SET created_at = '2026-01-01 12:23:30.123456Z'");
            String path = "/" + table;
            var first = get(path);
            assertThat(first.get("items")).hasSize(50);
            assertThat(first.get("has_more").asBoolean()).isTrue();
            var second = get(path + "?cursor=" + first.get("next_cursor").asText());
            assertThat(second.get("items")).hasSize(2);
            assertThat(second.get("has_more").asBoolean()).isFalse();
            var ids = new HashSet<UUID>();
            for (var page : List.of(first, second)) {
                for (JsonNode item : page.get("items")) {
                    assertThat(item.has("metadata") || item.has("lines")).isFalse();
                    ids.add(UUID.fromString(item.get("id").asText()));
                }
            }
            assertThat(ids).hasSize(52);
            assertThat(get(path + "?limit=100").get("items")).hasSize(52);
            for (String query : List.of("limit=1000", "limit=0", "cursor=bad")) {
                expect(400, "GET", path + "?" + query, null);
            }
        }
    }

    @Test
    void patchInvoicedTransactionReturnsConflictAndChangesNothing() {

        String id = create(seed("flight"));
        String path = "/transactions/" + id;

        var original = get(path);

        invoice(id);

        expect(409, "PATCH", path, Map.of(
                "total", 999.99,
                "tax_lines", List.of(),
                "fee_lines", List.of()
        ));

        assertThat(get(path)).isEqualTo(original);
    }

    @Test
    void patchSuccessfullyReplacesMetadata() {

        String path = "/transactions/" + create(seed("flight"));

        var metadata = seed("flight").withObject("/metadata");

        metadata.withObject("/coupons/0")
                .put("flight_number", "BA999");

        expect(200, "PATCH", path, Map.of(
                "metadata", metadata
        ));

        var updated = get(path);

        assertThat(updated.get("metadata"))
                .isEqualTo(metadata);

        assertThat(updated.at("/metadata/coupons/0/flight_number")
                .asText()).isEqualTo("BA999");
    }

    @Test
    void patchReplacesTaxAndFeeLinesWithoutAppending() {

        String path = "/transactions/" + create(seed("flight"));

        var taxes = List.of(
                Map.of("name", "VAT", "amount", 10),
                Map.of("name", "GST", "amount", 15)
        );

        var fees = List.of(
                Map.of("name", "Service Fee", "amount", 5)
        );

        expect(200, "PATCH", path, Map.of(
                "tax_lines", taxes,
                "fee_lines", fees
        ));

        var updated = get(path);

        assertThat(updated.get("tax_lines")).hasSize(2);
        assertThat(updated.get("fee_lines")).hasSize(1);

        assertThat(updated.at("/tax_lines/0/name").asText())
                .isEqualTo("VAT");

        assertThat(updated.at("/tax_lines/1/name").asText())
                .isEqualTo("GST");

        assertThat(updated.at("/fee_lines/0/name").asText())
                .isEqualTo("Service Fee");
    }
}
