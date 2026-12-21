package com.navan.travel.transaction;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

public enum TransactionType {
    FLIGHT, HOTEL, RAIL, NAVAN_FEE;

    @JsonValue
    public String wireName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static TransactionType stored(String type) {
        return valueOf(type.toUpperCase(Locale.ROOT));
    }
}
