package com.nischay.exchange.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TradeCursorTest {

    @Test
    void roundTripsOpaqueBase64UrlCursor() {
        TradeCursor original = new TradeCursor(42L, 3);
        String token = original.encode();
        assertThat(token).isNotBlank().doesNotContain("=");
        assertThat(TradeCursor.decode(token)).isEqualTo(original);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "!!!invalid!!!", "MTI", "MDow", "MTo=", "MTotMQ"})
    void rejectsMalformedOrOutOfRangeCursor(String token) {
        assertThatThrownBy(() -> TradeCursor.decode(token))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
