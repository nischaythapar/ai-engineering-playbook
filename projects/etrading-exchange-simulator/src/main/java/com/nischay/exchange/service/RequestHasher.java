package com.nischay.exchange.service;

import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Computes canonical lowercase SHA-256 request hashes (64 hex chars) over immutable
 * order submission fields for idempotency conflict detection (ADR-0005).
 */
public final class RequestHasher {

    private static final HexFormat HEX = HexFormat.of();

    private RequestHasher() {
    }

    public static String hashOrderRequest(
            Symbol symbol,
            OrderSide side,
            OrderType orderType,
            TimeInForce timeInForce,
            Long priceTicks,
            long quantity
    ) {
        Objects.requireNonNull(symbol, "symbol must not be null");
        Objects.requireNonNull(side, "side must not be null");
        Objects.requireNonNull(orderType, "orderType must not be null");
        Objects.requireNonNull(timeInForce, "timeInForce must not be null");

        String canonical = "v1|symbol=" + symbol.value()
                + "|side=" + side.name()
                + "|type=" + orderType.name()
                + "|tif=" + timeInForce.name()
                + "|priceTicks=" + (priceTicks == null ? "NULL" : priceTicks)
                + "|quantity=" + quantity;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable in JDK", e);
        }
    }
}
