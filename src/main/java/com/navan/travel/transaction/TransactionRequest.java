package com.navan.travel.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.navan.travel.common.MoneyValidator;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.navan.travel.common.ApiException.badRequest;
import static com.navan.travel.common.MoneyValidator.amount;

record TransactionRequest(
        @NotNull TransactionType type,
        @NotBlank @Size(max = 255) String externalId,
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
        @NotNull Instant occurredAt,
        @NotNull BigDecimal total,
        @NotNull List<TaxLine> taxLines,
        @NotNull List<FeeLine> feeLines,
        @NotNull JsonNode metadata) {

    TravelTransaction header(UUID id) {
        if (!externalId.strip().equals(externalId)) throw badRequest("Whitespace around external_id");
        if (!metadata.isObject()) throw badRequest("metadata must be an object");
        if (type == TransactionType.NAVAN_FEE) MetadataValidator.checkFeeKind(metadata);
        return new TravelTransaction(id, type, externalId, currency, occurredAt.truncatedTo(ChronoUnit.MICROS),
                amount(total), List.of(), List.of(), metadata);
    }

    TravelTransaction validated(TravelTransaction header, MetadataValidator validator) {
        validator.validate(type, metadata);
        var taxes = taxLines.stream().map(line -> {
            if (line == null || line.name() == null || line.name().isBlank()) throw badRequest("Invalid tax name");
            return new TaxLine(line.name(), MoneyValidator.rate(line.rate()), amount(line.amount()));
        }).toList();
        var fees = feeLines.stream().map(line -> {
            if (line == null || line.name() == null || line.name().isBlank()) throw badRequest("Invalid fee name");
            return new FeeLine(line.name(), amount(line.amount()));
        }).toList();
        return new TravelTransaction(header.id(), type, externalId, currency, header.occurredAt(),
                header.total(), taxes, fees, metadata);
    }
}
