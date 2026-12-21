package com.navan.travel.invoice;

import com.navan.travel.common.PageQuery;
import com.navan.travel.common.Pagination;
import com.navan.travel.common.StoredJson;
import com.navan.travel.transaction.FeeLine;
import com.navan.travel.transaction.TaxLine;
import com.navan.travel.transaction.TransactionType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.navan.travel.common.ApiException.missing;

@Repository
public class InvoiceRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final StoredJson json;

    public InvoiceRepository(NamedParameterJdbcTemplate jdbc, StoredJson json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public boolean references(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM invoice_lines WHERE transaction_id = :id)",
                Map.of("id", id), Boolean.class));
    }

    void lock(UUID id) {
        if (jdbc.queryForList("SELECT id FROM invoices WHERE id = :id FOR UPDATE",
                Map.of("id", id), UUID.class).isEmpty()) throw missing("Invoice", id);
    }

    private MapSqlParameterSource params(Invoice invoice) {
        return new MapSqlParameterSource("id", invoice.id()).addValue("currency", invoice.currency())
                .addValue("total", invoice.grandTotal()).addValue("taxes", json.write(invoice.taxRollup()))
                .addValue("fees", json.write(invoice.feeRollup()));
    }

    void insert(Invoice invoice) {
        jdbc.update("""
                INSERT INTO invoices (id, currency, grand_total, tax_rollup, fee_rollup)
                VALUES (:id, :currency, :total, CAST(:taxes AS jsonb), CAST(:fees AS jsonb))
                """, params(invoice));
        insertLines(invoice);
    }

    void replace(Invoice invoice) {
        jdbc.update("""
                UPDATE invoices SET currency = :currency, grand_total = :total,
                    tax_rollup = CAST(:taxes AS jsonb), fee_rollup = CAST(:fees AS jsonb),
                    updated_at = clock_timestamp() WHERE id = :id
                """, params(invoice));
        jdbc.update("DELETE FROM invoice_lines WHERE invoice_id = :id", Map.of("id", invoice.id()));
        insertLines(invoice);
    }

    private void insertLines(Invoice invoice) {
        var rows = IntStream.range(0, invoice.lines().size()).mapToObj(i -> {
            Invoice.Line line = invoice.lines().get(i);
            return new MapSqlParameterSource("invoice", invoice.id()).addValue("pos", i)
                    .addValue("source", line.transactionId()).addValue("type", line.type().wireName())
                    .addValue("external", line.externalId()).addValue("currency", line.currency())
                    .addValue("occurred", Timestamp.from(line.occurredAt())).addValue("total", line.total())
                    .addValue("metadata", json.write(line.metadata())).addValue("taxes", json.write(line.taxLines()))
                    .addValue("fees", json.write(line.feeLines()));
        }).toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate("""
                INSERT INTO invoice_lines (invoice_id, position, transaction_id, type, external_id,
                    currency, occurred_at, total, metadata, tax_lines, fee_lines)
                VALUES (:invoice, :pos, :source, :type, :external, :currency, :occurred, :total,
                    CAST(:metadata AS jsonb), CAST(:taxes AS jsonb), CAST(:fees AS jsonb))
                """, rows);
    }

    // Read the saved totals and lines together. A join to live transactions could change billing history.
    Invoice find(UUID id) {
        var params = Map.of("id", id);
        var header = jdbc.query("""
                SELECT currency, grand_total, tax_rollup, fee_rollup FROM invoices WHERE id = :id
                """, params, (rs, n) -> new Invoice(id, rs.getString("currency"), rs.getBigDecimal("grand_total"),
                json.list(rs.getString("tax_rollup"), TaxLine.class),
                json.list(rs.getString("fee_rollup"), FeeLine.class), java.util.List.of()))
                .stream().findFirst().orElseThrow(() -> missing("Invoice", id));
        var lines = jdbc.query("""
                SELECT transaction_id, type, external_id, currency, occurred_at, total, metadata, tax_lines, fee_lines
                FROM invoice_lines WHERE invoice_id = :id ORDER BY position
                """, params, (rs, n) -> new Invoice.Line(rs.getObject("transaction_id", UUID.class),
                TransactionType.stored(rs.getString("type")), rs.getString("external_id"), rs.getString("currency"),
                rs.getTimestamp("occurred_at").toInstant(), rs.getBigDecimal("total"), json.tree(rs.getString("metadata")),
                json.list(rs.getString("tax_lines"), TaxLine.class), json.list(rs.getString("fee_lines"), FeeLine.class)));
        return new Invoice(id, header.currency(), header.grandTotal(), header.taxRollup(), header.feeRollup(), lines);
    }

    void delete(UUID id) {
        jdbc.update("DELETE FROM invoices WHERE id = :id", Map.of("id", id));
    }

    record Summary(UUID id, String currency, BigDecimal grandTotal, Instant createdAt) implements Pagination.Summary {}

    Pagination.Page<Summary> list(Pagination page) {
        return PageQuery.fetch(jdbc, "SELECT id, currency, grand_total, created_at FROM invoices", page,
                (rs, n) -> new Summary(rs.getObject("id", UUID.class), rs.getString("currency"),
                        rs.getBigDecimal("grand_total"), rs.getTimestamp("created_at").toInstant()));
    }
}
