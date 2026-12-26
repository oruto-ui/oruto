package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.Win32FontLinkParser;
import org.glavo.oruto.spi.font.SystemFontProvider;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import static org.junit.jupiter.api.Assertions.*;

/// FontLink decoding is portable even without a Win32 registry.
@NotNullByDefault
final class Win32FontLinkParserTest {
    /// Duplicate scaled and unscaled links retain their first position.
    @Test void multiString() {
        String names = "MSYH.TTC,Microsoft YaHei UI,128,96\0MSYH.TTC,Microsoft YaHei UI\0"
                + "invalid\0empty.ttf,,1,2\0MEIRYO.TTC, Meiryo UI \0test.ttc,\u5b8b\u4f53\0\0extra.ttf,Extra";
        assertEquals(List.of("Microsoft YaHei UI", "Meiryo UI", "\u5b8b\u4f53"),
                Win32FontLinkParser.parse(names.getBytes(StandardCharsets.UTF_16LE)));
        assertTrue(Win32FontLinkParser.parse("\0\0").isEmpty());
    }

    /// The installed registry and font index can be queried without creating a window.
    @EnabledOnOs(OS.WINDOWS)
    @Test void systemLinks() {
        try (var host = new Win32PlatformHost()) {
            var provider = Objects.requireNonNull(host.queryCapability(SystemFontProvider.class));
            assertSame(provider, host.queryCapability(SystemFontProvider.class));
            assertFalse(provider.availableFonts().isEmpty());
            assertFalse(provider.familyFallbackLinks().isEmpty());
            assertTrue(provider.familyFallbackLinks().values().stream().noneMatch(List::isEmpty));
        }
    }
}
