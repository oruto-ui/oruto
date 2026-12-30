package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.core.control.FormatterCommitPolicy;
import org.glavo.oruto.core.control.StringConverter;
import org.glavo.oruto.core.control.TextFormatter;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Comprehensive tests for Slice 108C {@link StringConverter} and {@link TextFormatter}.
@NotNullByDefault
final class TextFormatterTest {
    private enum Mode { FAST, BALANCED, PRECISE }

    @Test
    void allBuiltInConvertersRoundTripCleanly() {
        var intConv = StringConverter.integer();
        assertEquals("42", intConv.toString(42));
        assertEquals(42, intConv.fromString("42"));
        assertNull(intConv.fromString("  "));

        var longConv = StringConverter.longValue();
        assertEquals(9_000_000_000L, longConv.fromString("9000000000"));
        assertEquals("9000000000", longConv.toString(9_000_000_000L));

        var dblConv = StringConverter.doubleValue(2, Locale.ROOT);
        assertEquals("3.14", dblConv.toString(3.14159));
        assertEquals(3.14, dblConv.fromString("3.14"), 1e-6);

        var decConv = StringConverter.bigDecimal();
        assertEquals(new BigDecimal("12.50"), decConv.fromString("12.50"));
        assertEquals("12.5", decConv.toString(new BigDecimal("12.50")));

        var dateFmt = DateTimeFormatter.ISO_LOCAL_DATE;
        var dateConv = StringConverter.localDate(dateFmt);
        var d = LocalDate.of(2026, 12, 30);
        assertEquals("2026-12-30", dateConv.toString(d));
        assertEquals(d, dateConv.fromString("2026-12-30"));

        var timeFmt = DateTimeFormatter.ofPattern("HH:mm");
        var timeConv = StringConverter.localTime(timeFmt);
        var t = LocalTime.of(14, 30);
        assertEquals("14:30", timeConv.toString(t));
        assertEquals(t, timeConv.fromString("14:30"));

        var durConv = StringConverter.duration();
        assertEquals(Duration.ofMillis(150), durConv.fromString("150ms"));
        assertEquals("150ms", durConv.toString(Duration.ofMillis(150)));
        assertEquals(Duration.ofSeconds(90), durConv.fromString("1m 30s"));
        assertEquals("1m 30s", durConv.toString(Duration.ofSeconds(90)));
        assertEquals(Duration.ofMillis(2500), durConv.fromString("2.5s"));
        assertEquals("2.5s", durConv.toString(Duration.ofMillis(2500)));

        var enumConv = StringConverter.enumValues(List.of(Mode.values()), m -> m.name().toLowerCase(Locale.ROOT));
        assertEquals("balanced", enumConv.toString(Mode.BALANCED));
        assertEquals(Mode.BALANCED, enumConv.fromString("balanced"));
        assertThrows(IllegalArgumentException.class, () -> enumConv.fromString("unknown"));
    }

    @Test
    void integerRangeFormatterHandlesIntermediateAndInvalidDrafts() {
        var fmt = TextFormatter.integerRange(-100, 100)
                .commitPolicy(FormatterCommitPolicy.LIVE_WHEN_VALID);

        assertInstanceOf(TextFormatter.ParseResult.Intermediate.class, fmt.parse(""));
        assertInstanceOf(TextFormatter.ParseResult.Intermediate.class, fmt.parse("-"));
        var valid = assertInstanceOf(TextFormatter.ParseResult.Valid.class, fmt.parse("-42"));
        assertEquals(-42, valid.value());
        assertInstanceOf(TextFormatter.ParseResult.Invalid.class, fmt.parse("abc"));
        assertInstanceOf(TextFormatter.ParseResult.Invalid.class, fmt.parse("9999"));
    }
}
