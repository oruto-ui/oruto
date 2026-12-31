package org.glavo.oruto.spi.tests;

import org.glavo.oruto.spi.font.SystemFontCatalog;
import org.glavo.oruto.spi.font.SystemFontDescriptor;
import java.nio.file.Path;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Detached font metadata and locale-aware family discovery.
@NotNullByDefault
final class SystemFontCatalogTest {
    /// The legacy constructor omits optional metadata, and snapshots never borrow caller collections.
    @Test void metadata() {
        var path = Path.of("example.ttc");
        var regular = new SystemFontDescriptor("Example", 400, false, false, path, 0, 0, 0, 0,
                false, false, false, List.of());
        assertFalse(regular.isColor());
        assertTrue(regular.aliases().isEmpty());
        var labels = new ArrayList<>(List.of("Localized Name"));
        var bold = new SystemFontDescriptor("Example", 700, true, false, path, 1, 1, 2, 4,
                true, false, true, labels);
        var catalog = new SystemFontCatalog(List.of(regular, bold), Map.of("sans-serif", labels));
        labels.clear();
        assertTrue(bold.isColor());
        assertTrue(bold.variable());
        assertEquals(2, bold.unicodeRangeHi());
        assertSame(bold, catalog.match(" localized NAME ", 400, false));
        assertSame(regular, catalog.match("example", 700, false));
        assertEquals("Localized Name", catalog.genericFamilyFallbacks("sans-serif", Locale.US).getFirst());
        assertThrows(UnsupportedOperationException.class, () -> bold.aliases().clear());
    }

    /// Explicit scripts take precedence over regional defaults.
    @Test void regionalPreferences() {
        for (String tag : List.of("zh-Hans", "zh-CN", "zh-SG", "zh-Hans-HK")) {
            assertEquals("Microsoft YaHei UI",
                    SystemFontCatalog.genericFamilies("system-ui", Locale.forLanguageTag(tag)).getFirst());
        }
        for (String tag : List.of("zh-Hant", "zh-TW", "zh-HK", "zh-MO", "zh-Hant-CN")) {
            assertEquals("Microsoft JhengHei UI",
                    SystemFontCatalog.genericFamilies("sans-serif", Locale.forLanguageTag(tag)).getFirst());
        }
        assertEquals("Yu Gothic UI", SystemFontCatalog.genericFamilies("system-ui", Locale.JAPAN).getFirst());
        assertEquals("Malgun Gothic", SystemFontCatalog.genericFamilies("system-ui", Locale.KOREA).getFirst());
        assertEquals("Segoe UI Emoji", SystemFontCatalog.genericFamilies("emoji", Locale.US).getFirst());
        assertFalse(SystemFontCatalog.genericFamilies("monospace", Locale.US).isEmpty());
        assertFalse(SystemFontCatalog.genericFamilies("serif", Locale.US).isEmpty());
    }
}
