package com.navan.travel.invoice;

import com.navan.travel.common.Pagination;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/invoices")
class InvoiceController {
    private final InvoiceService service;

    InvoiceController(InvoiceService service) {
        this.service = service;
    }

    /** Creates a snapshot of one or more distinct transactions in the same currency. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Invoice create(@RequestBody InvoiceRequest request) {
        return service.create(request);
    }

    /** Returns the stored invoice lines and totals without recalculating them from current transactions. */
    @GetMapping("/{id}")
    Invoice get(@PathVariable UUID id) {
        return service.get(id);
    }

    /**
     * Returns invoice summaries newest first. Pages default to 50 items and accept limits from 1 to 100.
     * Pass the previous page's {@code next_cursor} as {@code cursor} to continue.
     */
    @GetMapping
    Pagination.Page<InvoiceRepository.Summary> list(@RequestParam(defaultValue = "50") int limit,
                                                    @RequestParam(required = false) String cursor) {
        return service.list(Pagination.parse(limit, cursor));
    }

    /** Atomically replaces the entire invoice snapshot using the supplied transaction IDs. */
    @PatchMapping("/{id}")
    Invoice replace(@PathVariable UUID id, @RequestBody InvoiceRequest request) {
        return service.replace(id, request);
    }

    /** Deletes the invoice and its snapshot lines while preserving the original transactions. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
