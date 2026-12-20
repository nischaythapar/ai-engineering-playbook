/**
 * Application orchestration layer: per-instrument single-writer command coordinator,
 * bounded ingress queues, idempotency checks, and read-query facades.
 *
 * <p>Allowed dependencies: {@code domain}, {@code engine}, {@code persistence}.
 */
package com.nischay.exchange.service;
