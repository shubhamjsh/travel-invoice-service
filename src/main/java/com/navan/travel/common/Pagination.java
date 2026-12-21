package com.navan.travel.common;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static com.navan.travel.common.ApiException.badRequest;

public record Pagination(int limit, Instant createdAt, UUID id) {
    public interface Summary {
        Instant createdAt();
        UUID id();
    }

    public record Page<T>(List<T> items, boolean hasMore, String nextCursor) {}

    public static Pagination parse(int limit, String cursor) {
        if (limit < 1 || limit > 100) throw badRequest("limit must be between 1 and 100");
        if (cursor == null) return new Pagination(limit, null, null);
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int separator = raw.indexOf('|');
            return new Pagination(limit, Instant.parse(raw.substring(0, separator)),
                    UUID.fromString(raw.substring(separator + 1)));
        } catch (RuntimeException e) {
            throw badRequest("Invalid cursor");
        }
    }

    public <T extends Summary> Page<T> page(List<T> rows) {
        if (rows.size() <= limit) return new Page<>(rows, false, null);
        T last = rows.get(limit - 1);
        String key = last.createdAt() + "|" + last.id();
        String cursor = Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8));
        return new Page<>(rows.subList(0, limit), true, cursor);
    }
}
