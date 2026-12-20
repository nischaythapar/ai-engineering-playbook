package com.nischay.exchange.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.OrderType;
import com.nischay.exchange.domain.Symbol;
import com.nischay.exchange.domain.TimeInForce;
import org.junit.jupiter.api.Test;

class RequestHasherTest {

    @Test
    void producesDeterministic64CharLowercaseHexHash() {
        String h1 = RequestHasher.hashOrderRequest(
                Symbol.of("ACME"), OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_050L, 100L);
        String h2 = RequestHasher.hashOrderRequest(
                Symbol.of("ACME"), OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_050L, 100L);

        assertThat(h1).isEqualTo(h2).hasSize(64).matches("^[0-9a-f]{64}$");
    }

    @Test
    void distinguishesEveryImmutableRequestField() {
        String base = RequestHasher.hashOrderRequest(
                Symbol.of("ACME"), OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_050L, 100L);
        String diffSymbol = RequestHasher.hashOrderRequest(
                Symbol.of("NOVA"), OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_050L, 100L);
        String diffSide = RequestHasher.hashOrderRequest(
                Symbol.of("ACME"), OrderSide.SELL, OrderType.LIMIT, TimeInForce.GTC, 10_050L, 100L);
        String diffPrice = RequestHasher.hashOrderRequest(
                Symbol.of("ACME"), OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_055L, 100L);
        String diffQty = RequestHasher.hashOrderRequest(
                Symbol.of("ACME"), OrderSide.BUY, OrderType.LIMIT, TimeInForce.GTC, 10_050L, 101L);
        String marketNullPrice = RequestHasher.hashOrderRequest(
                Symbol.of("ACME"), OrderSide.BUY, OrderType.MARKET, TimeInForce.IOC, null, 100L);

        assertThat(base).isNotIn(diffSymbol, diffSide, diffPrice, diffQty, marketNullPrice);
    }
}
