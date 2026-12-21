package com.navan.travel.transaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.navan.travel.common.Pagination;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/transactions")
class TransactionController {
    private final TransactionService service;
    private final ObjectMapper mapper;

    TransactionController(TransactionService service, ObjectMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    /** Creates a transaction. A duplicate external ID returns HTTP 409 with the existing transaction ID. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TravelTransaction create(@Valid @RequestBody TransactionRequest request) {
        return service.create(request);
    }

    /** Returns the transaction with its metadata, tax lines and fee lines. */
    @GetMapping("/{id}")
    TravelTransaction get(@PathVariable UUID id) {
        return service.get(id);
    }

    /**
     * Returns transaction summaries newest first. Pages default to 50 items and accept limits from 1 to
     * 100. Pass the previous page's {@code next_cursor} as {@code cursor} to continue.
     */
    @GetMapping
    Pagination.Page<TransactionRepository.Summary> list(@RequestParam(defaultValue = "50") int limit,
                                                        @RequestParam(required = false) String cursor) {
        return service.list(Pagination.parse(limit, cursor));
    }

    /**
     * Updates an unbilled transaction. Omitted fields stay unchanged. Supplied objects and lists replace
     * the entire field.
     */
    @PatchMapping("/{id}")
    TravelTransaction patch(@PathVariable UUID id, @RequestBody JsonNode body) {
        return service.patch(id, TransactionPatch.parse(body, mapper));
    }

    /** Deletes the transaction unless an invoice references it, in which case the API returns HTTP 409. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
