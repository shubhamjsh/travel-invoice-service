package com.navan.travel.transaction;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static com.navan.travel.common.ApiException.badRequest;

record TransactionPatch(BigDecimal total, Instant occurredAt, List<TaxLine> taxLines,
                        List<FeeLine> feeLines, JsonNode metadata) {
    private static final Set<String> FIELDS = Set.of("total", "occurred_at", "tax_lines", "fee_lines", "metadata");

    static TransactionPatch parse(JsonNode body, ObjectMapper mapper) {
        if (!body.isObject() || body.isEmpty()) throw badRequest("Expected at least one change");
        body.properties().forEach(field -> {
            if (!FIELDS.contains(field.getKey()) || field.getValue().isNull()) {
                throw badRequest("Invalid patch field: " + field.getKey());
            }
        });
        try {
            return mapper.treeToValue(body, TransactionPatch.class);
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            throw badRequest("Invalid patch value");
        }
    }

    TransactionRequest apply(TravelTransaction current) {
        return new TransactionRequest(current.type(), current.externalId(), current.currency(),
                occurredAt == null ? current.occurredAt() : occurredAt,
                total == null ? current.total() : total,
                taxLines == null ? current.taxLines() : taxLines,
                feeLines == null ? current.feeLines() : feeLines,
                metadata == null ? current.metadata() : metadata);
    }
}
