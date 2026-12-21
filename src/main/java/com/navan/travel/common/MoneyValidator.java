package com.navan.travel.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class MoneyValidator {
    private MoneyValidator() {}

    public static BigDecimal amount(BigDecimal value) {
        return exact(value, 19, 2, "amount");
    }

    public static BigDecimal rate(BigDecimal value) {
        return value == null ? null : exact(value, 9, 6, "rate");
    }

    private static BigDecimal exact(BigDecimal value, int precision, int scale, String field) {
        if (value == null) throw ApiException.badRequest("Missing " + field);
        try {
            // Reject values that would round when stored in the PostgreSQL NUMERIC column.
            BigDecimal normalized = value.setScale(scale, RoundingMode.UNNECESSARY);
            if (normalized.precision() <= precision) return normalized;
        } catch (ArithmeticException ignored) {
            // Reject any rounding and report the supported precision below.
        }
        throw ApiException.badRequest(field + " must fit decimal(" + precision + "," + scale + ")");
    }
}
