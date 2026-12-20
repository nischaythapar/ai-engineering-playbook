package com.nischay.exchange.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class TickConverterTest {

    @Test
    void roundTripExact() {
        PriceTicks ticks = PriceTicks.of(10_050L);
        BigDecimal decimal = TickConverter.toDecimal(ticks, 2);
        assertThat(decimal).isEqualByComparingTo("100.50");
        assertThat(decimal.toPlainString()).isEqualTo("100.50");
        assertThat(TickConverter.toTicks(decimal, 2)).isEqualTo(ticks);

        assertThat(TickConverter.toTicks(new BigDecimal("1.5"), 3)).isEqualTo(PriceTicks.of(1_500L));
        assertThat(TickConverter.toTicks(new BigDecimal("10.000"), 2)).isEqualTo(PriceTicks.of(1_000L));
        assertThat(TickConverter.toDecimal(PriceTicks.of(42L), 0).toPlainString()).isEqualTo("42");
        assertThat(TickConverter.toTicks(TickConverter.toDecimal(PriceTicks.of(Long.MAX_VALUE), 0), 0))
                .isEqualTo(PriceTicks.of(Long.MAX_VALUE));
    }

    @Test
    void rejectsSubTickPrecision() {
        assertThatThrownBy(() -> TickConverter.toTicks(new BigDecimal("10.005"), 2))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void rejectsLongOverflowAndExtremeExponentFast() {
        BigDecimal tooLarge = new BigDecimal("92233720368547758.08"); // Long.MAX_VALUE + 1 at scale 2
        assertThatThrownBy(() -> TickConverter.toTicks(tooLarge, 2))
                .isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> TickConverter.toTicks(new BigDecimal("1E+100000000"), 2))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void rejectsNonPositiveNullAndInvalidScale() {
        assertThatThrownBy(() -> TickConverter.toTicks(BigDecimal.ZERO, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TickConverter.toTicks(new BigDecimal("-1.00"), 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TickConverter.toTicks(null, 2))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> TickConverter.toDecimal(null, 2))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> TickConverter.toDecimal(PriceTicks.of(100L), -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TickConverter.toDecimal(PriceTicks.of(100L), 9))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
