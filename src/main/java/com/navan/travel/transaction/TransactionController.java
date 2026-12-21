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

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TravelTransaction create(@Valid @RequestBody TransactionRequest request) {
        return service.create(request);
    }

    @GetMapping("/{id}")
    TravelTransaction get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping
    Pagination.Page<TransactionRepository.Summary> list(@RequestParam(defaultValue = "50") int limit,
                                                        @RequestParam(required = false) String cursor) {
        return service.list(Pagination.parse(limit, cursor));
    }

    @PatchMapping("/{id}")
    TravelTransaction patch(@PathVariable UUID id, @RequestBody JsonNode body) {
        return service.patch(id, TransactionPatch.parse(body, mapper));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
