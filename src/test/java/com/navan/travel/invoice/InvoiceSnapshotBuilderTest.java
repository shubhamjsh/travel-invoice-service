package com.navan.travel.invoice;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.navan.travel.common.ApiException;
import com.navan.travel.transaction.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InvoiceSnapshotBuilderTest {
    private TravelTransaction source(String total, String rate) {
        return new TravelTransaction(UUID.randomUUID(), TransactionType.FLIGHT, "ref", "EUR", Instant.EPOCH,
                new BigDecimal(total), List.of(new TaxLine("VAT", rate == null ? null : new BigDecimal(rate),
                new BigDecimal("0.10"))), List.of(new FeeLine("YQ", new BigDecimal("0.20"))),
                JsonNodeFactory.instance.objectNode().put("origin", "TXL"));
    }

    @Test
    void normalizesRatesPreservesDistinctGroupsAndSumsOnlyGrossTotals() {
        var sources = List.of(source("1.10", "0.07"), source("2.20", "0.070000"),
                source("3.30", "0.10"), source("4.40", null), source("5.50", "0"));
        var invoice = InvoiceSnapshotBuilder.build(UUID.randomUUID(), sources);
        assertThat(invoice.grandTotal()).isEqualByComparingTo("16.50");
        assertThat(invoice.taxRollup()).hasSize(4);
        assertThat(invoice.taxRollup().getFirst().amount()).isEqualByComparingTo("0.20");
        assertThat(invoice.taxRollup().get(2).rate()).isNull();
        assertThat(invoice.feeRollup()).containsExactly(new FeeLine("YQ", new BigDecimal("1.00")));
        assertThat(invoice.lines().getFirst().metadata()).isNotSameAs(sources.getFirst().metadata());
    }

    @Test
    void rejectsGrandTotalThatCannotFitDatabasePrecision() {
        var sources = List.of(source("99999999999999999.99", null), source("0.01", null));
        assertThatThrownBy(() -> InvoiceSnapshotBuilder.build(UUID.randomUUID(), sources))
                .isInstanceOf(ApiException.class);
    }
}
