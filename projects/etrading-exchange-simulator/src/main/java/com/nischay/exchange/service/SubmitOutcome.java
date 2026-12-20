package com.nischay.exchange.service;

import com.nischay.exchange.domain.Execution;
import com.nischay.exchange.domain.Order;
import java.util.List;
import java.util.Objects;

/**
 * Result of an order submission or idempotent replay returned by {@link ExchangeService}.
 */
public record SubmitOutcome(
        Order order,
        List<Execution> fills,
        boolean idempotentReplay,
        boolean rejected
) {

    public SubmitOutcome {
        Objects.requireNonNull(order, "order must not be null");
        fills = List.copyOf(Objects.requireNonNull(fills, "fills must not be null"));
    }
}
