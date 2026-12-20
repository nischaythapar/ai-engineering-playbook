package com.nischay.exchange.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class OrderCursorTest {

    @Test
    void roundTripsInstantWithNanosAndOrderId() {
        Instant ts = Instant.ofEpochSecond(1_766_230_000L, 123_456_000);
        UUID id = UUID.fromString("8f2b9d14-7a3e-4c11-9e10-12a34b56c789");
        OrderCursor cursor = new OrderCursor(ts, id);

        String encoded = cursor.encode();
        assertEquals(cursor, OrderCursor.decode(encoded));
    }

    @Test
    void roundTripsZeroNanos() {
        Instant ts = Instant.ofEpochSecond(1_766_230_000L, 0);
        UUID id = UUID.fromString("8f2b9d14-7a3e-4c11-9e10-12a34b56c789");
        OrderCursor cursor = new OrderCursor(ts, id);
        assertEquals(cursor, OrderCursor.decode(cursor.encode()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "!!!not-base64!!!", "bm9fY29sb24", "YWJjOjEyMw", "MTIzLmFiYzowMDAwMDAwMC0wMDAwLTAwMDAtMDAwMC0wMDAwMDAwMDAwMDA"})
    void rejectsMalformedTokens(String bad) {
        assertThrows(IllegalArgumentException.class, () -> OrderCursor.decode(bad));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "1766230000.-1:8f2b9d14-7a3e-4c11-9e10-12a34b56c789",
            "1766230000.1000000000:8f2b9d14-7a3e-4c11-9e10-12a34b56c789"
    })
    void rejectsOutOfRangeNanos(String raw) {
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> OrderCursor.decode(encoded));
    }
}
