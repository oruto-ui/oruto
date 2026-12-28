package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.platform.xdg.*;
import org.glavo.oruto.platform.xdg.internal.XdgCall;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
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
final class XdgMetadataAndProviderTest {
    /// Checks every declared ABI without opening a display.
    @Test void metadata() throws IOException {
        var path = "META-INF/native-image/org.glavo.oruto/oruto-platform-xdg/reachability-metadata.json";
        try (@Nullable InputStream in = XdgPlatformHost.class.getModule().getResourceAsStream(path)) {
            assertNotNull(in);
            String actual = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(actual.contains("reflection"));
            assertTrue(actual.contains("captureCallState"));
            assertEquals(XdgCall.metadata(), actual);
        }
    }

    /// Discovery must work without loading any XDG shared object.
    @Test void discovery() {
        var provider = ServiceLoader.load(PlatformHostProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("xdg")).findFirst().orElseThrow();
        assertEquals(100, provider.priority());
        assertEquals(PlatformHostKind.NATIVE, provider.kind());
        assertThrows(IllegalArgumentException.class, () -> provider.create(Map.of("xdg.backend", "invalid")));
        if (!provider.isAvailable()) assertThrows(UnsupportedOperationException.class, XdgPlatformHost::new);
    }

    /// Rejects non-XDG and headless sessions, including blank forwarded variables.
    @Test void sessions() {
        assertTrue(XdgPlatformHostProvider.isAvailable("Linux", 8, "wayland-0", null));
        for (String bsd : java.util.List.of("FreeBSD", "OpenBSD", "NetBSD")) {
            assertTrue(XdgPlatformHostProvider.isAvailable(bsd, 8, null, ":0"));
            assertTrue(XdgPlatformHostProvider.isAvailable(bsd, 8, "wayland-1", ""));
            assertFalse(XdgPlatformHostProvider.isAvailable(bsd, 8, null, " "));
            assertEquals(0xa02, XdgCall.shmFlags(bsd));
        }
        assertEquals(0xc2, XdgCall.shmFlags("Linux"));
        assertFalse(XdgPlatformHostProvider.isAvailable("Android Linux", 8, null, ":1"));
        assertTrue(XdgPlatformHostProvider.isAvailable("LINUX", 8, null, ":0"));
        assertFalse(XdgPlatformHostProvider.isAvailable("Linux", 8, " ", null));
        assertFalse(XdgPlatformHostProvider.isAvailable("Linux", 4, null, ":1"));
        assertFalse(XdgPlatformHostProvider.isAvailable("Mac OS X", 8, null, ":1"));
        assertFalse(XdgPlatformHostProvider.isAvailable("Windows 11", 8, "wayland-0", ":1"));
    }

    /// Android discovery does not require a display server.
    @Test
    @org.junit.jupiter.api.parallel.ResourceLock(org.junit.jupiter.api.parallel.Resources.SYSTEM_PROPERTIES)
    void androidDiscovery() {
        String previous = System.getProperty("os.name", "");
        try {
            System.setProperty("os.name", "Android");
            assertFalse(new XdgPlatformHostProvider().isAvailable());
        } finally {
            System.setProperty("os.name", previous);
        }
    }
}
