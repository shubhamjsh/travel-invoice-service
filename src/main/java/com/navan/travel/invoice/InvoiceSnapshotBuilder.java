package com.navan.travel.invoice;

import com.navan.travel.common.ApiException;
import com.navan.travel.common.MoneyValidator;
import com.navan.travel.transaction.FeeLine;
import com.navan.travel.transaction.TaxLine;
import com.navan.travel.transaction.TravelTransaction;

import java.math.BigDecimal;
import java.util.*;

import static com.navan.travel.common.MoneyValidator.amount;

final class InvoiceSnapshotBuilder {
    private record TaxKey(String name, BigDecimal rate) {}

    private InvoiceSnapshotBuilder() {}

    static Invoice build(UUID id, List<TravelTransaction> sources) {
        String currency = sources.getFirst().currency();
        // Sum gross amounts with exact decimal arithmetic. Adding tax and fee rollups again would double count them.
        BigDecimal total = BigDecimal.ZERO;
        Map<TaxKey, BigDecimal> taxes = new LinkedHashMap<>();
        Map<String, BigDecimal> fees = new LinkedHashMap<>();
        List<Invoice.Line> lines = new ArrayList<>();
        for (TravelTransaction t : sources) {
            if (!currency.equals(t.currency())) {
                throw ApiException.conflict("MIXED_CURRENCY", "All transactions must share a currency");
            }
            total = total.add(t.total());
            for (TaxLine tax : t.taxLines()) {
                var key = new TaxKey(tax.name(), MoneyValidator.rate(tax.rate()));
                taxes.merge(key, tax.amount(), BigDecimal::add);
            }
            for (FeeLine fee : t.feeLines()) {
                fees.merge(fee.name(), fee.amount(), BigDecimal::add);
            }
            lines.add(new Invoice.Line(t.id(), t.type(), t.externalId(), t.currency(), t.occurredAt(),
                    t.total(), t.metadata().deepCopy(), List.copyOf(t.taxLines()), List.copyOf(t.feeLines())));
        }
        var taxRollup = taxes.entrySet().stream()
                .map(e -> new TaxLine(e.getKey().name(), e.getKey().rate(), amount(e.getValue()))).toList();
        var feeRollup = fees.entrySet().stream()
                .map(e -> new FeeLine(e.getKey(), amount(e.getValue()))).toList();
        return new Invoice(id, currency, amount(total), taxRollup, feeRollup, List.copyOf(lines));
    }
}
