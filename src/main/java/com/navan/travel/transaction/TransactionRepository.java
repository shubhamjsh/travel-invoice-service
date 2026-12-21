package com.navan.travel.transaction;

import com.navan.travel.common.PageQuery;
import com.navan.travel.common.Pagination;
import com.navan.travel.common.StoredJson;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.stream.IntStream;

import static com.navan.travel.common.ApiException.missing;

@Repository
public class TransactionRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final StoredJson json;

    public TransactionRepository(NamedParameterJdbcTemplate jdbc, StoredJson json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private MapSqlParameterSource params(TravelTransaction t) {
        return new MapSqlParameterSource("id", t.id())
                .addValue("external", t.externalId()).addValue("type", t.type().wireName())
                .addValue("currency", t.currency()).addValue("occurred", Timestamp.from(t.occurredAt()))
                .addValue("total", t.total()).addValue("metadata", json.write(t.metadata()));
    }

    // PostgreSQL resolves concurrent inserts through the UNIQUE constraint on external_id.
    boolean tryInsert(TravelTransaction header) {
        return !jdbc.queryForList("""
                INSERT INTO transactions (id, external_id, type, currency, occurred_at, total, metadata)
                VALUES (:id, :external, :type, :currency, :occurred, :total, CAST(:metadata AS jsonb))
                ON CONFLICT (external_id) DO NOTHING RETURNING id
                """, params(header), UUID.class).isEmpty();
    }

    Optional<UUID> existingId(String externalId) {
        return jdbc.queryForList("SELECT id FROM transactions WHERE external_id = :external",
                Map.of("external", externalId), UUID.class).stream().findFirst();
    }

    void lock(UUID id) {
        if (jdbc.queryForList("SELECT id FROM transactions WHERE id = :id FOR UPDATE",
                Map.of("id", id), UUID.class).isEmpty()) throw missing("Transaction", id);
    }

    TravelTransaction find(UUID id) {
        return load(List.of(id), false).getFirst();
    }

    public List<TravelTransaction> lockForInvoice(List<UUID> ids) {
        return load(ids, true);
    }

    private List<TravelTransaction> load(List<UUID> ids, boolean lockForInvoice) {
        var params = Map.of("ids", ids);
        String query = """
                SELECT id, external_id, type, currency, occurred_at, total, metadata
                FROM transactions WHERE id IN (:ids) ORDER BY id
                """ + (lockForInvoice ? " FOR SHARE" : "");
        Map<UUID, TravelTransaction> headers = new HashMap<>();
        jdbc.query(query, params, rs -> {
            TravelTransaction t = readHeader(rs);
            headers.put(t.id(), t);
        });
        for (UUID id : ids) {
            if (!headers.containsKey(id)) throw missing("Transaction", id);
        }
        Map<UUID, List<TaxLine>> taxes = new HashMap<>();
        Map<UUID, List<FeeLine>> fees = new HashMap<>();
        jdbc.query("""
                SELECT transaction_id, name, rate, amount FROM transaction_tax_lines
                WHERE transaction_id IN (:ids) ORDER BY transaction_id, position
                """, params, rs -> {
            taxes.computeIfAbsent(rs.getObject("transaction_id", UUID.class), k -> new ArrayList<>())
                    .add(new TaxLine(rs.getString("name"), rs.getBigDecimal("rate"), rs.getBigDecimal("amount")));
        });
        jdbc.query("""
                SELECT transaction_id, name, amount FROM transaction_fee_lines
                WHERE transaction_id IN (:ids) ORDER BY transaction_id, position
                """, params, rs -> {
            fees.computeIfAbsent(rs.getObject("transaction_id", UUID.class), k -> new ArrayList<>())
                    .add(new FeeLine(rs.getString("name"), rs.getBigDecimal("amount")));
        });
        // The database locks in UUID order. Invoice positions follow client order.
        return ids.stream().map(id -> {
            var h = headers.get(id);
            return new TravelTransaction(id, h.type(), h.externalId(), h.currency(), h.occurredAt(), h.total(),
                    taxes.getOrDefault(id, List.of()), fees.getOrDefault(id, List.of()), h.metadata());
        }).toList();
    }

    private TravelTransaction readHeader(ResultSet rs) throws SQLException {
        return new TravelTransaction(rs.getObject("id", UUID.class), TransactionType.stored(rs.getString("type")),
                rs.getString("external_id"), rs.getString("currency"), rs.getTimestamp("occurred_at").toInstant(),
                rs.getBigDecimal("total"), List.of(), List.of(), json.tree(rs.getString("metadata")));
    }

    void update(TravelTransaction t, boolean taxesChanged, boolean feesChanged) {
        jdbc.update("""
                UPDATE transactions SET occurred_at = :occurred, total = :total,
                    metadata = CAST(:metadata AS jsonb), updated_at = clock_timestamp()
                WHERE id = :id
                """, params(t));
        if (taxesChanged) {
            jdbc.update("DELETE FROM transaction_tax_lines WHERE transaction_id = :id", Map.of("id", t.id()));
            insertTaxes(t.id(), t.taxLines());
        }
        if (feesChanged) {
            jdbc.update("DELETE FROM transaction_fee_lines WHERE transaction_id = :id", Map.of("id", t.id()));
            insertFees(t.id(), t.feeLines());
        }
    }

    void insertTaxes(UUID id, List<TaxLine> lines) {
        if (lines.isEmpty()) return;
        var rows = IntStream.range(0, lines.size()).mapToObj(i -> {
            TaxLine line = lines.get(i);
            return new MapSqlParameterSource("id", id).addValue("pos", i)
                    .addValue("name", line.name()).addValue("rate", line.rate(), java.sql.Types.NUMERIC)
                    .addValue("amount", line.amount());
        }).toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate("""
                INSERT INTO transaction_tax_lines (transaction_id, position, name, rate, amount)
                VALUES (:id, :pos, :name, :rate, :amount)
                """, rows);
    }

    void insertFees(UUID id, List<FeeLine> lines) {
        if (lines.isEmpty()) return;
        var rows = IntStream.range(0, lines.size()).mapToObj(i -> {
            FeeLine line = lines.get(i);
            return new MapSqlParameterSource("id", id).addValue("pos", i)
                    .addValue("name", line.name()).addValue("amount", line.amount());
        }).toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate("""
                INSERT INTO transaction_fee_lines (transaction_id, position, name, amount)
                VALUES (:id, :pos, :name, :amount)
                """, rows);
    }

    void delete(UUID id) {
        jdbc.update("DELETE FROM transactions WHERE id = :id", Map.of("id", id));
    }

    record Summary(UUID id, String externalId, TransactionType type, String currency,
                   BigDecimal total, Instant occurredAt, Instant createdAt) implements Pagination.Summary {}

    Pagination.Page<Summary> list(Pagination page) {
        return PageQuery.fetch(jdbc, """
                SELECT id, external_id, type, currency, total, occurred_at, created_at FROM transactions
                """, page, (rs, n) -> new Summary(rs.getObject("id", UUID.class), rs.getString("external_id"),
                TransactionType.stored(rs.getString("type")), rs.getString("currency"), rs.getBigDecimal("total"),
                rs.getTimestamp("occurred_at").toInstant(), rs.getTimestamp("created_at").toInstant()));
    }
}
