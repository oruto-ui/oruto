package org.glavo.oruto.i18n.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.i18n.*;
import org.glavo.oruto.i18n.compiler.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.time.format.FormatStyle;

/// Matching, direction and localized presentation.
@NotNullByDefault
final class LocaleMatcherAndFormatterTest {
    /// Script fallback precedes generic language fallback.
    @Test void locale() {
        var hans = Locale.forLanguageTag("zh-Hans");
        var taiwan = Locale.forLanguageTag("zh-Hant-TW");
        var available = List.of(Locale.ENGLISH, Locale.CHINESE, Locale.CHINA, hans, taiwan);
        assertEquals(hans, LocaleMatcher.resolve(Locale.forLanguageTag("zh-Hans-CN"), available, Locale.ENGLISH));
        assertEquals(taiwan, LocaleMatcher.resolve(Locale.forLanguageTag("zh-Hant-HK"), available, Locale.ENGLISH));
        var withHk = List.of(Locale.ENGLISH, taiwan, Locale.forLanguageTag("zh-HK"));
        assertEquals(Locale.forLanguageTag("zh-HK"), LocaleMatcher.resolve(Locale.forLanguageTag("zh-Hant-HK"), withHk, Locale.ENGLISH));
        assertEquals(Locale.ENGLISH, LocaleMatcher.resolve(Locale.ROOT, List.of(Locale.of("", "US")), Locale.ENGLISH));
        assertEquals(Locale.ENGLISH, LocaleMatcher.resolve(Locale.UK, available, hans));
        assertEquals(hans, LocaleMatcher.resolve(Locale.GERMANY, available, hans));
        for (String tag : List.of("ar", "he", "fa", "az-Arab")) assertTrue(LocaleMatcher.isRightToLeft(Locale.forLanguageTag(tag)));
        for (String tag : List.of("en", "zh", "ja", "ar-Latn")) assertFalse(LocaleMatcher.isRightToLeft(Locale.forLanguageTag(tag)));
        var value = new StringBuilder();
        BidiIsolate.append(value, "x", false);
        BidiIsolate.append(value, "id", true);
        assertEquals("x\u2068id\u2069", value.toString());
        assertEquals("\u2068id\u2069", BidiIsolate.wrap("id"));
    }

    /// Uses the requested locale and ISO currency independently.
    @Test void format() {
        assertEquals("1,234", LocaleFormatter.formatInteger(Locale.US, 1234));
        assertEquals("1.234,50", LocaleFormatter.formatNumber(Locale.GERMANY, 1234.5, 2, 2));
        assertEquals("25%", LocaleFormatter.formatPercent(Locale.US, .25, 0));
        assertEquals("$12.50", LocaleFormatter.formatCurrency(Locale.US, 12.5, "USD"));
        assertEquals("1.5 KiB", LocaleFormatter.formatByteSize(Locale.US, 1536));
        assertEquals("1 MiB", LocaleFormatter.formatByteSize(Locale.US, 1_048_525));
        var date = LocalDate.of(2026, 12, 25);
        assertTrue(LocaleFormatter.formatDate(Locale.US, date, FormatStyle.LONG).contains("December"));
        assertTrue(LocaleFormatter.formatDateTime(Locale.US, date.atStartOfDay(ZoneOffset.UTC),
                FormatStyle.MEDIUM, FormatStyle.SHORT).contains("2026"));
    }
}
