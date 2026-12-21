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

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Invoice create(@RequestBody InvoiceRequest request) {
        return service.create(request);
    }

    @GetMapping("/{id}")
    Invoice get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping
    Pagination.Page<InvoiceRepository.Summary> list(@RequestParam(defaultValue = "50") int limit,
                                                    @RequestParam(required = false) String cursor) {
        return service.list(Pagination.parse(limit, cursor));
    }

    @PatchMapping("/{id}")
    Invoice replace(@PathVariable UUID id, @RequestBody InvoiceRequest request) {
        return service.replace(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
