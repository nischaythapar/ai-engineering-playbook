package com.nischay.exchange.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.TimeInForce;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.List;

/**
 * Immutable request and response DTOs aligned with {@code docs/API_SPEC.md} v1.2.
 * Internal persistence entities are never exposed directly.
 */
public final class ApiDtos {

    private ApiDtos() {
    }

    public record SubmitOrderRequest(
            @NotBlank(message = "clientOrderId is required")
            @Pattern(regexp = "\\A[a-zA-Z0-9._:-]{1,64}\\z",
                    message = "clientOrderId must match [a-zA-Z0-9._:-]{1,64}")
            String clientOrderId,

            @NotBlank(message = "symbol is required")
            @Pattern(regexp = "\\A[A-Z0-9]{1,12}\\z",
                    message = "symbol must match [A-Z0-9]{1,12}")
            String symbol,

            @NotNull(message = "side is required")
            OrderSide side,

            @NotNull(message = "orderType is required")
            OrderType orderType,

            TimeInForce timeInForce,

            @Positive(message = "priceTicks must be > 0 when provided")
            Long priceTicks,

            @NotNull(message = "quantity is required")
            @Positive(message = "quantity must be > 0")
            Long quantity
    ) {
    }

    public record OrderFillDto(
            String tradeId,
            long engineSeq,
            int fillIndex,
            long priceTicks,
            long quantity,
            Instant executedAt
    ) {
    }

    public record OrderEventDto(
            long instrumentId,
            long engineSeq,
            int eventIndex,
            String orderId,
            String eventType,
            String payloadJson,
            String correlationId,
            Instant occurredAt
    ) {
    }

    public record OrderResponseDto(
            String orderId,
            String clientOrderId,
            String traderId,
            String symbol,
            String side,
            String orderType,
            Long priceTicks,
            long originalQty,
            long filledQty,
            long remainingQty,
            long canceledQty,
            String status,
            String reasonCode,
            Long acceptedEngineSeq,
            long lastEngineSeq,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            List<OrderFillDto> fills,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            List<OrderEventDto> events,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record OrderListResponseDto(
            List<OrderResponseDto> orders,
            String nextCursor
    ) {
    }

    public record InstrumentDto(
            String symbol,
            String name,
            int tickScale,
            long tickSizeTicks,
            long lotSize,
            long minPriceTicks,
            long maxPriceTicks,
            long minQuantity,
            long maxQuantity,
            String status
    ) {
    }

    public record BookLevelDto(
            long priceTicks,
            long totalQty,
            int orderCount
    ) {
    }

    public record OrderBookResponseDto(
            String symbol,
            int tickScale,
            long asOfEngineSeq,
            Long bestBidTicks,
            Long bestAskTicks,
            Long spreadTicks,
            List<BookLevelDto> bids,
            List<BookLevelDto> asks,
            Instant capturedAt
    ) {
    }

    public record TradeDto(
            String tradeId,
            long engineSeq,
            int fillIndex,
            String aggressorSide,
            long priceTicks,
            long quantity,
            Instant executedAt
    ) {
    }

    public record TradeHistoryResponseDto(
            String symbol,
            List<TradeDto> trades,
            String nextCursor
    ) {
    }
}
