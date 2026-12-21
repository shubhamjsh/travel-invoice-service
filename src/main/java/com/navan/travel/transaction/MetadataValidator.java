package com.navan.travel.transaction;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.navan.travel.common.ApiException.badRequest;
import static com.navan.travel.common.MoneyValidator.amount;

@Component
class MetadataValidator {
    private final ObjectMapper mapper;
    private final Validator validator;

    MetadataValidator(ObjectMapper mapper, Validator validator) {
        this.mapper = mapper;
        this.validator = validator;
    }

    sealed interface Metadata {}
    record Flight(@NotBlank String origin, @NotBlank String destination, @NotNull BigDecimal fare,
                  @NotEmpty List<@NotNull @Valid Coupon> coupons) implements Metadata {}
    record Coupon(@NotBlank String flightNumber, String carrier, @NotBlank String from, @NotBlank String to,
                  @NotNull Instant departure, @NotNull Instant arrival) {}

    record Hotel(@NotBlank String name, @NotNull @Valid Address address, @NotNull LocalDate checkIn,
                 @NotNull LocalDate checkOut, @Positive int nights, @NotNull BigDecimal roomRatePerNight,
                 List<@NotNull @Valid Extra> extras) implements Metadata {}
    record Address(@NotBlank String street, @NotBlank String city, @NotBlank String country) {}
    record Extra(@NotBlank String name, @NotNull BigDecimal amount) {}

    record Rail(@NotEmpty List<@NotNull @Valid Leg> legs) implements Metadata {}
    record Leg(@NotBlank String origin, @NotBlank String destination, @NotNull Instant departure,
               @NotNull Instant arrival, String trainNumber, @JsonProperty("class") String travelClass) {}

    enum FeeKind {
        @JsonProperty("trip_fee") TRIP_FEE,
        @JsonProperty("agent_call_fee") AGENT_CALL_FEE
    }
    record NavanFee(@NotNull FeeKind feeKind, String description, String relatedExternalId) implements Metadata {}

    static void checkFeeKind(JsonNode metadata) {
        String kind = metadata.path("fee_kind").asText();
        if (!"trip_fee".equals(kind) && !"agent_call_fee".equals(kind)) throw badRequest("Unknown fee_kind");
    }

    void validate(TransactionType type, JsonNode json) {
        Class<? extends Metadata> target = switch (type) {
            case FLIGHT -> Flight.class;
            case HOTEL -> Hotel.class;
            case RAIL -> Rail.class;
            case NAVAN_FEE -> NavanFee.class;
        };
        Metadata value;
        try {
            // Validate known metadata fields while preserving extensions in the original JSON.
            value = mapper.readerFor(target)
                    .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(json);
        } catch (IOException | IllegalArgumentException e) {
            throw badRequest("Malformed " + type.wireName() + " metadata");
        }
        var violations = validator.validate(value);
        if (!violations.isEmpty()) {
            var error = violations.iterator().next();
            throw badRequest("metadata." + error.getPropertyPath() + " " + error.getMessage());
        }
        switch (value) {
            case Flight flight -> {
                amount(flight.fare());
                flight.coupons().forEach(c -> checkTimes(c.departure(), c.arrival()));
            }
            case Hotel hotel -> {
                if (!hotel.checkOut().isAfter(hotel.checkIn())) throw badRequest("Invalid hotel dates");
                amount(hotel.roomRatePerNight());
                if (hotel.extras() != null) hotel.extras().forEach(e -> amount(e.amount()));
            }
            case Rail rail -> rail.legs().forEach(leg -> checkTimes(leg.departure(), leg.arrival()));
            case NavanFee fee -> { /* Binding enforces the fee kind. */ }
        }
    }

    private static void checkTimes(Instant departure, Instant arrival) {
        if (!arrival.isAfter(departure)) throw badRequest("Arrival must follow departure");
    }
}
