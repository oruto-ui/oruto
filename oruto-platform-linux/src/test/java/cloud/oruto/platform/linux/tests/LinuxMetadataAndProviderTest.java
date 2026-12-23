package cloud.oruto.platform.linux.tests;

import cloud.oruto.platform.linux.*;
import cloud.oruto.platform.linux.internal.LinuxCall;
import cloud.oruto.spi.host.PlatformHostKind;
import cloud.oruto.spi.host.PlatformHostProvider;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Discovery and native-image contracts independent of the current desktop.
@NotNullByDefault
final class LinuxMetadataAndProviderTest {
    /// Checks every declared ABI without opening a display.
    @Test void metadata() throws IOException {
        var path = "META-INF/native-image/cloud.oruto/oruto-platform-linux/reachability-metadata.json";
        try (@Nullable InputStream in = LinuxPlatformHost.class.getModule().getResourceAsStream(path)) {
            assertNotNull(in);
            String actual = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(actual.contains("reflection"));
            assertEquals(LinuxCall.metadata(), actual);
        }
    }

    /// Discovery must work without loading any Linux shared object.
    @Test void discovery() {
        var provider = ServiceLoader.load(PlatformHostProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("linux")).findFirst().orElseThrow();
        assertEquals(100, provider.priority());
        assertEquals(PlatformHostKind.NATIVE, provider.kind());
        assertThrows(IllegalArgumentException.class, () -> provider.create(Map.of("linux.backend", "invalid")));
        if (!provider.isAvailable()) assertThrows(UnsupportedOperationException.class, LinuxPlatformHost::new);
    }

    /// Rejects non-Linux and headless sessions, including blank forwarded variables.
    @Test void sessions() {
        assertTrue(LinuxPlatformHostProvider.isAvailable("Linux", 8, "wayland-0", null));
        assertTrue(LinuxPlatformHostProvider.isAvailable("LINUX", 8, null, ":0"));
        assertFalse(LinuxPlatformHostProvider.isAvailable("Linux", 8, " ", null));
        assertFalse(LinuxPlatformHostProvider.isAvailable("Linux", 4, null, ":1"));
        assertFalse(LinuxPlatformHostProvider.isAvailable("Mac OS X", 8, null, ":1"));
        assertFalse(LinuxPlatformHostProvider.isAvailable("Windows 11", 8, "wayland-0", ":1"));
    }
}
