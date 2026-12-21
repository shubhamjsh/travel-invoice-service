package com.navan.travel.invoice;

import com.navan.travel.common.Pagination;
import com.navan.travel.transaction.TransactionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class InvoiceService {
    private final TransactionRepository transactions;
    private final InvoiceRepository invoices;
    private final int maxItems;

    public InvoiceService(TransactionRepository transactions, InvoiceRepository invoices,
                          @Value("${travel.max-invoice-items}") int maxItems) {
        this.transactions = transactions;
        this.invoices = invoices;
        this.maxItems = maxItems;
    }

    private Invoice snapshot(UUID id, InvoiceRequest request) {
        var ids = request.ids(maxItems);
        return InvoiceSnapshotBuilder.build(id, transactions.lockForInvoice(ids));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Invoice create(InvoiceRequest request) {
        var invoice = snapshot(UUID.randomUUID(), request);
        invoices.insert(invoice);
        return invoice;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Invoice get(UUID id) {
        return invoices.find(id);
    }

    public Pagination.Page<InvoiceRepository.Summary> list(Pagination page) {
        return invoices.list(page);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Invoice replace(UUID id, InvoiceRequest request) {
        // Serialize replacement with deletion and commit the header and all snapshot lines together.
        invoices.lock(id);
        var invoice = snapshot(id, request);
        invoices.replace(invoice);
        return invoice;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(UUID id) {
        invoices.lock(id);
        invoices.delete(id);
    }
}
