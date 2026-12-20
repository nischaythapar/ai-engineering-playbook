package com.nischay.exchange.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nischay.exchange.domain.Order;
import com.nischay.exchange.domain.OrderId;
import com.nischay.exchange.domain.OrderSide;
import com.nischay.exchange.domain.PriceTicks;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class PriceLevelTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");
    private static final String HASH = "b".repeat(64);

    private static Order limitBuy(String clientId, long price, long qty, long seq) {
        return Order.acceptNewLimit(
                OrderId.deterministic("trader-alpha", clientId),
                1L, "trader-alpha", clientId, HASH,
                OrderSide.BUY, PriceTicks.of(price), qty, seq, NOW
        );
    }

    @Test
    void maintainsFifoAndAggregates() {
        PriceLevel level = new PriceLevel(PriceTicks.of(100L));
        Order a = limitBuy("a", 100L, 40L, 1L);
        Order b = limitBuy("b", 100L, 60L, 2L);

        level.addTail(a);
        level.addTail(b);
        assertThat(level.orderCount()).isEqualTo(2);
        assertThat(level.totalQty()).isEqualTo(100L);
        assertThat(level.peekOldest()).isSameAs(a);

        assertThat(level.popOldest()).isSameAs(a);
        assertThat(level.orderCount()).isEqualTo(1);
        assertThat(level.totalQty()).isEqualTo(60L);

        b.applyFill(20L, 3L, NOW);
        level.recordPartialFill(20L);
        assertThat(level.totalQty()).isEqualTo(40L);

        assertThat(level.popOldest()).isSameAs(b);
        assertThat(level.isEmpty()).isTrue();
        assertThat(level.totalQty()).isZero();
    }

    @Test
    void guardsTotalQtyOverflow() {
        PriceLevel level = new PriceLevel(PriceTicks.of(100L));
        level.addTail(limitBuy("a", 100L, Long.MAX_VALUE, 1L));
        Order b = limitBuy("b", 100L, 1L, 2L);
        assertThatThrownBy(() -> level.addTail(b))
                .isInstanceOf(ArithmeticException.class);
        assertThat(level.orderCount()).isEqualTo(1);
        assertThat(level.totalQty()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void rejectsWrongPriceLevelOrder() {
        PriceLevel level = new PriceLevel(PriceTicks.of(100L));
        assertThatThrownBy(() -> level.addTail(limitBuy("bad", 101L, 10L, 1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
