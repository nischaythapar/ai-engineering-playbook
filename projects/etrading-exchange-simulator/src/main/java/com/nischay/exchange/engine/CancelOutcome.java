package com.nischay.exchange.engine;

/**
 * Domain outcome of a cancellation attempt inside {@link MatchingEngine}.
 */
public enum CancelOutcome {
    OK,
    NOT_FOUND,
    ACCESS_DENIED,
    NOT_CANCELABLE
}
