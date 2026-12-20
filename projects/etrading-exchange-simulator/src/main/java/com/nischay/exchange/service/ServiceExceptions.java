package com.nischay.exchange.service;

/**
 * Typed service-layer exceptions mapped cleanly to RFC 9457 ProblemDetail error codes in M5.
 */
public final class ServiceExceptions {

    private ServiceExceptions() {
    }

    public static final class InstrumentNotFoundException extends RuntimeException {
        public InstrumentNotFoundException(String symbol) {
            super("Instrument not found: " + symbol);
        }
    }

    public static final class OrderNotFoundException extends RuntimeException {
        public OrderNotFoundException(String orderId) {
            super("Order not found: " + orderId);
        }
    }

    public static final class OrderAccessDeniedException extends RuntimeException {
        public OrderAccessDeniedException(String orderId) {
            super("Caller does not own order: " + orderId);
        }
    }

    public static final class OrderNotCancelableException extends RuntimeException {
        public OrderNotCancelableException(String orderId, String status) {
            super("Order " + orderId + " is not cancelable in status: " + status);
        }
    }

    public static final class IdempotencyConflictException extends RuntimeException {
        public IdempotencyConflictException(String clientOrderId) {
            super("Idempotency key '" + clientOrderId + "' reused with a different request payload");
        }
    }

    public static final class QueueFullException extends RuntimeException {
        public QueueFullException(String symbol) {
            super("Command queue full for instrument: " + symbol);
        }
    }

    public static final class PartitionRecoveringException extends RuntimeException {
        public PartitionRecoveringException(String symbol) {
            super("Instrument partition is recovering: " + symbol);
        }
    }
}
