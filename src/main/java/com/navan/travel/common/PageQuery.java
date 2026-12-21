package com.navan.travel.common;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Timestamp;

public final class PageQuery {
    private PageQuery() {}

    // The projection and table are constant SQL supplied by the repository.
    public static <T extends Pagination.Summary> Pagination.Page<T> fetch(
            NamedParameterJdbcTemplate jdbc, String select, Pagination page, RowMapper<T> mapper) {
        // Both list endpoints cap pages at 100. Fetch one extra row in SQL to detect the next page.
        var params = new MapSqlParameterSource("limit", page.limit() + 1);
        if (page.id() != null) {
            select += " WHERE (created_at, id) < (:created, :id)";
            params.addValue("created", Timestamp.from(page.createdAt())).addValue("id", page.id());
        }
        return page.page(jdbc.query(select + " ORDER BY created_at DESC, id DESC LIMIT :limit", params, mapper));
    }
}
