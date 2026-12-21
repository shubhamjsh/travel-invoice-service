package com.navan.travel.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TravelTransaction(
        UUID id, TransactionType type, String externalId, String currency, Instant occurredAt,
        BigDecimal total, List<TaxLine> taxLines, List<FeeLine> feeLines, JsonNode metadata) {}
