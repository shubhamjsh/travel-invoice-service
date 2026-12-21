package com.navan.travel.transaction;

import com.navan.travel.common.ApiException;
import com.navan.travel.common.Pagination;
import com.navan.travel.invoice.InvoiceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class TransactionService {
    private final TransactionRepository transactions;
    private final InvoiceRepository invoices;
    private final MetadataValidator metadata;

    public TransactionService(TransactionRepository transactions, InvoiceRepository invoices, MetadataValidator metadata) {
        this.transactions = transactions;
        this.invoices = invoices;
        this.metadata = metadata;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TravelTransaction create(TransactionRequest request) {
        var header = request.header(UUID.randomUUID());
        for (int attempt = 0; attempt < 3; attempt++) {
            // Keep the header and both line batches in one transaction so a failed batch rolls back the header.
            if (transactions.tryInsert(header)) {
                // A duplicate may contain stale nested data. Validate only the winning insert.
                var saved = request.validated(header, metadata);
                transactions.insertTaxes(saved.id(), saved.taxLines());
                transactions.insertFees(saved.id(), saved.feeLines());
                return saved;
            }
            // Use a fresh statement snapshot. A concurrent delete can remove the winner.
            var existing = transactions.existingId(header.externalId());
            if (existing.isPresent()) throw ApiException.duplicate(existing.get());
        }
        throw ApiException.retryLater();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TravelTransaction get(UUID id) {
        return transactions.find(id);
    }

    public Pagination.Page<TransactionRepository.Summary> list(Pagination page) {
        return transactions.list(page);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TravelTransaction patch(UUID id, TransactionPatch patch) {
        lockUnbilled(id);
        var request = patch.apply(transactions.find(id));
        var updated = request.validated(request.header(id), metadata);
        transactions.update(updated, patch.taxLines() != null, patch.feeLines() != null);
        return updated;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(UUID id) {
        lockUnbilled(id);
        transactions.delete(id);
    }

    private void lockUnbilled(UUID id) {
        // PATCH and DELETE must hold this lock through commit so billing cannot race the membership check.
        transactions.lock(id);
        // Check after taking the lock so a just-committed invoice is visible.
        if (invoices.references(id)) {
            throw ApiException.conflict("TRANSACTION_INVOICED", "Transaction is on an invoice");
        }
    }
}
