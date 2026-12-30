package dev.marvinkek.axiombridge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PackBuilderTest {

    @Test
    void theVersionStaysSmall() {
        assertEquals(List.of(1, 363, 1300),
                PackBuilder.version(Instant.parse("2026-12-30T21:40:00Z").toEpochMilli()));
    }
}
