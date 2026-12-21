package com.navan.travel;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ConcurrencyIntegrationTest extends ApiTest {
    private List<Result> race(Callable<Result> first, Callable<Result> second) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return first.call();
            });
            var b = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return second.call();
            });
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }

    @Test
    void overlappingCreatesPersistOneAggregateAndReportTheSameId() throws Exception {
        var flight = seed("flight");
        var responses = race(() -> send("POST", "/transactions", flight),
                             () -> send("POST", "/transactions", flight));
        assertThat(responses).extracting(Result::status).containsExactlyInAnyOrder(201, 409);
        var id = responses.getFirst().body().get("id");
        assertThat(id).isNotNull().isEqualTo(responses.getLast().body().get("id"));
        for (String table : List.of("transactions", "transaction_tax_lines", "transaction_fee_lines")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class)).isEqualTo(1);
        }
    }

    @Test
    void creationAndPatchAgreeOnWhichCommittedVersionWasBilled() throws Exception {
        String id = create(seed("flight"));
        String path = "/transactions/" + id;
        var responses = race(() -> send("POST", "/invoices", Map.of("transaction_id", id)),
                () -> send("PATCH", path, Map.of("total", 250, "fee_lines", List.of())));
        var invoice = responses.getFirst();
        assertThat(invoice.status()).isEqualTo(201);
        int status = responses.getLast().status();
        assertThat(status).isIn(200, 409);
        var line = invoice.body().at("/lines/0");
        assertThat(line.get("total").intValue()).isEqualTo(status == 200 ? 250 : 220);
        assertThat(line.get("fee_lines")).hasSize(status == 200 ? 0 : 1);
        assertThat(get(path).get("total")).isEqualTo(line.get("total"));
        expect(409, "PATCH", path, Map.of("total", 1));
    }

    @Test
    void simultaneousReplacementsNeverMixTotalsAndChildren() throws Exception {
        String path = "/transactions/" + create(seed("rail"));
        var responses = race(() -> send("PATCH", path, change(1)), () -> send("PATCH", path, change(2)));
        assertThat(responses).extracting(Result::status).containsOnly(200);
        var saved = get(path);
        assertThat(saved).isIn(responses.getFirst().body(), responses.getLast().body());
        int version = saved.get("total").intValue();
        assertThat(saved.at("/tax_lines/0/amount").intValue()).isEqualTo(version);
        assertThat(saved.at("/fee_lines/0/amount").intValue()).isEqualTo(version);
    }

    private Map<String, Object> change(int version) {
        var line = Map.of("name", "v" + version, "amount", version);
        return Map.of("total", version, "tax_lines", List.of(line), "fee_lines", List.of(line));
    }

    @Test
    void invoicePatchAndDeleteSerializeAtTheHeader() throws Exception {
        String first = create(seed("flight"));
        String second = create(seed("hotel"));
        String path = "/invoices/" + invoice(first);
        var responses = race(() -> send("PATCH", path, Map.of("transaction_id", second)),
                () -> send("DELETE", path, null));
        assertThat(responses.getFirst().status()).isIn(200, 404);
        assertThat(responses.getLast().status()).isEqualTo(204);
        expect(404, "GET", path, null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM invoice_lines", Integer.class)).isZero();
        get("/transactions/" + first);
        get("/transactions/" + second);
    }
}
