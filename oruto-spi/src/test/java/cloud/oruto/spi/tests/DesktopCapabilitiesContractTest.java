package cloud.oruto.spi.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.ime.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Desktop actions, battery policy and input privacy.
@NotNullByDefault
class DesktopCapabilitiesContractTest {
    /// Rejects shell protocols and encoded control characters before dispatch.
    @Test void actions() {
        for (String value : List.of("http://example.org", "HTTPS://example.org/a%20b", "mailto:a@example.org")) {
            var uri = URI.create(value);
            assertSame(uri, DesktopLaunchCapability.validateExternalUri(uri));
        }
        for (String value : List.of("file:///etc/passwd", "javascript:alert(1)", "cmd:/c", "ms-msdt:x", "relative",
                "vbscript:a", "https:/missing", "https://", "https://example.org/%00", "mailto:a%0d%0Ato:b",
                "https://example.org/%7f", "mailto:a\r\nb", "mailto:a\0b"))
            assertThrows(IllegalArgumentException.class, () -> DesktopLaunchCapability.validateExternalUri(URI.create(value)));
        assertThrows(IllegalArgumentException.class, () -> DesktopLaunchCapability.validateExternalUri(null));
        assertThrows(IllegalArgumentException.class, () -> DesktopLaunchCapability.validateLocalPath(null));
        assertThrows(IllegalArgumentException.class, () -> DesktopLaunchCapability.validateLocalPath(Path.of("a\0b")));
        assertEquals(Path.of("b").toAbsolutePath(), DesktopLaunchCapability.validateLocalPath(Path.of("a", "..", "b")));
    }

    /// Unknown and charging states do not imply energy constraints.
    @Test void power() {
        for (int p : new int[]{-2, 101})
            assertThrows(IllegalArgumentException.class, () -> new SystemPowerState(PowerSource.BATTERY, p, false, false));
        for (int p = -1; p <= 100; p++) {
            for (var source : PowerSource.values()) {
                assertEquals(source == PowerSource.BATTERY && p >= 0 && p <= 20,
                        new SystemPowerState(source, p, false, false).prefersReducedFrameRate());
                assertFalse(new SystemPowerState(source, p, true, false).prefersReducedFrameRate());
                assertTrue(new SystemPowerState(source, p, true, true).prefersReducedFrameRate());
            }
        }
    }

    /// Fluent copies preserve secure defaults.
    @Test void hints() {
        for (var mode : ImeInputMode.values()) {
            boolean prose = mode == ImeInputMode.TEXT || mode == ImeInputMode.SEARCH;
            assertEquals(new ImeInputOptions(mode, false, prose, prose), ImeInputOptions.of(mode));
        }
        var password = ImeInputOptions.of(ImeInputMode.PASSWORD).withMultiline(true).withAutocorrect(true).withAutocapitalize(true);
        assertTrue(password.multiline());
        assertFalse(password.autocorrect());
        assertFalse(password.autocapitalize());
    }
}
