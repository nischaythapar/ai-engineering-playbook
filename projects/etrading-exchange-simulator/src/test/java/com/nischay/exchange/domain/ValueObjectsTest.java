package com.nischay.exchange.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ValueObjectsTest {

    @Test
    void createsValidValues() {
        Symbol s1 = Symbol.of("ACME");
        Symbol s2 = Symbol.of("ACME");
        assertThat(s1).isEqualTo(s2).hasToString("ACME");

        PriceTicks p1 = PriceTicks.of(10_050L);
        PriceTicks p2 = PriceTicks.of(10_050L);
        assertThat(p1).isEqualTo(p2).hasToString("10050");
        assertThat(p1.compareTo(PriceTicks.of(10_075L))).isNegative();

        Quantity q1 = Quantity.of(100L);
        Quantity q2 = Quantity.of(40L);
        assertThat(q1.plus(q2)).isEqualTo(Quantity.of(140L));
        assertThat(q1.compareTo(q2)).isPositive();
    }

    @Test
    void supportsFullSigned64BitLongRangeInternally() {
        // Ensures we do NOT artificially impose JS safe-integer cap inside Java domain (F-03).
        long aboveJsSafeMax = 9_007_199_254_740_992L;
        assertThat(PriceTicks.of(aboveJsSafeMax).value()).isEqualTo(aboveJsSafeMax);
        assertThat(Quantity.of(Long.MAX_VALUE).value()).isEqualTo(Long.MAX_VALUE);
        assertThatThrownBy(() -> Quantity.of(Long.MAX_VALUE).plus(Quantity.of(1L)))
                .isInstanceOf(ArithmeticException.class);
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    void rejectsNonPositiveTicksAndQuantity(long invalid) {
        assertThatThrownBy(() -> PriceTicks.of(invalid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Quantity.of(invalid))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullOperandInQuantityPlus() {
        assertThatThrownBy(() -> Quantity.of(10L).plus(null))
                .isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "acme", "ACME-1", "ABCDEFGHIJKLM", "AC ME", "ACME$", "ACME\n", "ACME\r\n", "\nACME", "ACME\r"})
    void rejectsInvalidSymbol(String invalid) {
        if (invalid == null) {
            assertThatThrownBy(() -> Symbol.of(null))
                    .isInstanceOf(NullPointerException.class);
        } else {
            assertThatThrownBy(() -> Symbol.of(invalid))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void orderSideOppositeReturnsCounterSide() {
        assertThat(OrderSide.BUY.opposite()).isEqualTo(OrderSide.SELL);
        assertThat(OrderSide.SELL.opposite()).isEqualTo(OrderSide.BUY);
    }
}
