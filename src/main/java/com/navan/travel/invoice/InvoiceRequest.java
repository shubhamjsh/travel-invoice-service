package com.navan.travel.invoice;

import com.navan.travel.common.ApiException;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static com.navan.travel.common.ApiException.badRequest;

record InvoiceRequest(UUID transactionId, List<UUID> transactionIds) {
    List<UUID> ids(int maximum) {
        if ((transactionId == null) == (transactionIds == null)) {
            throw badRequest("Supply either transaction_id or transaction_ids");
        }
        if (transactionId != null) return List.of(transactionId);
        if (transactionIds.isEmpty() || transactionIds.size() > maximum || transactionIds.stream().anyMatch(id -> id == null)) {
            throw badRequest("Expected between 1 and " + maximum + " transaction IDs");
        }
        if (new HashSet<>(transactionIds).size() != transactionIds.size()) {
            throw ApiException.conflict("DUPLICATE_TRANSACTION_ID", "Repeated transaction on invoice");
        }
        return List.copyOf(transactionIds);
    }
}
