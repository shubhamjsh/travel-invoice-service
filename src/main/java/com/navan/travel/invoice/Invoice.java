package com.navan.travel.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.navan.travel.transaction.FeeLine;
import com.navan.travel.transaction.TaxLine;
import com.navan.travel.transaction.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record Invoice(UUID id, String currency, BigDecimal grandTotal, List<TaxLine> taxRollup,
                      List<FeeLine> feeRollup, List<Line> lines) {
    public record Line(UUID transactionId, TransactionType type, String externalId, String currency,
                       Instant occurredAt, BigDecimal total, JsonNode metadata,
                       List<TaxLine> taxLines, List<FeeLine> feeLines) {}
}
