package com.nischay.exchange.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Fail-fast validated configuration properties for the exchange simulator.
 */
@Validated
@ConfigurationProperties(prefix = "exchange")
public record ExchangeProperties(
        @DefaultValue("1024") @Min(16) @Max(100_000) int commandQueueCapacity,
        @DefaultValue("5000") @Min(100) @Max(60_000) long shutdownDrainTimeoutMs,
        @DefaultValue("10") @Min(1) @Max(50) int defaultBookDepth,
        @DefaultValue("50") @Min(1) @Max(50) int maxBookDepth,
        @DefaultValue("50") @Min(1) @Max(200) int defaultTradePageSize,
        @DefaultValue("200") @Min(1) @Max(200) int maxTradePageSize
) {
}
