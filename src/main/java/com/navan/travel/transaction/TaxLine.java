package com.navan.travel.transaction;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TaxLine(String name, BigDecimal rate, BigDecimal amount) {}
