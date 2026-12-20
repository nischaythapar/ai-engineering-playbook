package com.nischay.exchange.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable L2 order book snapshot safe for lock-free publication via {@code AtomicReference}.
 */
public record OrderBookSnapshot(
        Symbol symbol,
        int tickScale,
        long asOfEngineSeq,
        PriceTicks bestBidTicks,
        PriceTicks bestAskTicks,
        List<BookLevelSnapshot> bids,
        List<BookLevelSnapshot> asks,
        Instant capturedAt
) {

    public OrderBookSnapshot {
        Objects.requireNonNull(symbol, "symbol must not be null");
        if (tickScale < 0 || tickScale > 8) {
            throw new IllegalArgumentException("tickScale must be between 0 and 8, got: " + tickScale);
        }
        if (asOfEngineSeq < 0) {
            throw new IllegalArgumentException("asOfEngineSeq must be >= 0, got: " + asOfEngineSeq);
        }
        bids = List.copyOf(Objects.requireNonNull(bids, "bids must not be null"));
        asks = List.copyOf(Objects.requireNonNull(asks, "asks must not be null"));
        Objects.requireNonNull(capturedAt, "capturedAt must not be null");
        if (bestBidTicks != null && bestAskTicks != null && bestBidTicks.value() >= bestAskTicks.value()) {
            throw new IllegalArgumentException(
                    "Crossed or locked book snapshot: bestBidTicks=" + bestBidTicks
                            + ", bestAskTicks=" + bestAskTicks);
        }
        validateSideOrdering(bids, true, bestBidTicks, "bids", "bestBidTicks");
        validateSideOrdering(asks, false, bestAskTicks, "asks", "bestAskTicks");
    }

    private static void validateSideOrdering(
            List<BookLevelSnapshot> levels,
            boolean descending,
            PriceTicks bestPrice,
            String sideName,
            String bestName
    ) {
        if (levels.isEmpty()) {
            if (bestPrice != null) {
                throw new IllegalArgumentException(
                        bestName + " must be null when " + sideName + " is empty");
            }
            return;
        }
        if (!levels.get(0).priceTicks().equals(bestPrice)) {
            throw new IllegalArgumentException(
                    bestName + " (" + bestPrice + ") must match first level price ("
                            + levels.get(0).priceTicks() + ") in " + sideName);
        }
        for (int i = 1; i < levels.size(); i++) {
            long prev = levels.get(i - 1).priceTicks().value();
            long curr = levels.get(i).priceTicks().value();
            boolean validOrder = descending ? (curr < prev) : (curr > prev);
            if (!validOrder) {
                throw new IllegalArgumentException(
                        sideName + " must be strictly " + (descending ? "descending" : "ascending")
                                + " with no duplicates: " + prev + " followed by " + curr);
            }
        }
    }

    /**
     * Exact integer spread ({@code bestAskTicks - bestBidTicks}), or {@code null} if either side is empty.
     */
    public Long spreadTicks() {
        if (bestBidTicks == null || bestAskTicks == null) {
            return null;
        }
        return Math.subtractExact(bestAskTicks.value(), bestBidTicks.value());
    }
}
