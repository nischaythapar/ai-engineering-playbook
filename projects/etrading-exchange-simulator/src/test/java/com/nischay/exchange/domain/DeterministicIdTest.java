package com.nischay.exchange.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DeterministicIdTest {

    @Test
    void orderIdIsDeterministicAndCollisionSafeAcrossDelimiterSplits() {
        OrderId first = OrderId.deterministic("trader-alpha", "cli-001");
        OrderId second = OrderId.deterministic("trader-alpha", "cli-001");
        OrderId otherTrader = OrderId.deterministic("trader-beta", "cli-001");
        OrderId otherClient = OrderId.deterministic("trader-alpha", "cli-002");

        // Length-prefix guard prevents "a:b"+"c" colliding with "a"+"b:c".
        OrderId splitOne = OrderId.deterministic("a:b", "c");
        OrderId splitTwo = OrderId.deterministic("a", "b:c");

        assertThat(first).isEqualTo(second);
        assertThat(first).isNotEqualTo(otherTrader);
        assertThat(first).isNotEqualTo(otherClient);
        assertThat(splitOne).isNotEqualTo(splitTwo);
    }

    @Test
    void ofRejectsNullUuidConsistently() {
        assertThatThrownBy(() -> OrderId.of(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> TradeId.of(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void orderIdRejectsNullBlankWhitespaceAndControlChars() {
        assertThatThrownBy(() -> OrderId.deterministic(null, "cli-001"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> OrderId.deterministic("trader-alpha", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> OrderId.deterministic(" ", "cli-001"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderId.deterministic("trader-alpha", ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderId.deterministic(" trader-alpha", "cli-001"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderId.deterministic("trader-alpha", "cli-001\n"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderId.deterministic("trader-alpha", "cli\t001"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tradeIdIsDeterministicAndUniqueAcrossInstrumentSeqAndFill() {
        TradeId t1 = TradeId.deterministic(1L, 42L, 0);
        TradeId t1Replay = TradeId.deterministic(1L, 42L, 0);
        TradeId diffFill = TradeId.deterministic(1L, 42L, 1);
        TradeId diffSeq = TradeId.deterministic(1L, 43L, 0);
        TradeId diffInst = TradeId.deterministic(2L, 42L, 0);

        assertThat(t1).isEqualTo(t1Replay);
        assertThat(t1).isNotIn(diffFill, diffSeq, diffInst);
        assertThat(diffFill).isNotEqualTo(diffSeq);
    }

    @Test
    void tradeIdRejectsInvalidCoordinates() {
        assertThatThrownBy(() -> TradeId.deterministic(0L, 1L, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradeId.deterministic(1L, 0L, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TradeId.deterministic(1L, 1L, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
