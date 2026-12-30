package org.glavo.oruto.spi.tests;

import org.glavo.oruto.spi.gpu.GPUBackendKind;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Android discovery without an SDK or installed drivers.
@NotNullByDefault
final class AndroidContractsTest {
    /// Native Image can identify the OS as Linux.
    @Test void sessionHints() {
        assertTrue(HostEnvironmentInfo.isAndroidEnvironment("Android", null, null));
        assertTrue(HostEnvironmentInfo.isAndroidEnvironment("Linux", "/system", null));
        assertTrue(HostEnvironmentInfo.isAndroidEnvironment("Linux", null, "/data"));
        assertFalse(HostEnvironmentInfo.isAndroidEnvironment("Linux", " ", ""));
    }

    /// Only Android window backends reach the driver probe.
    @Test void windowSupport() {
        for (var kind : GPUBackendKind.values()) {
            boolean supported = kind == GPUBackendKind.VULKAN || kind == GPUBackendKind.GLES3;
            assertEquals(supported, new Provider(kind).isAvailable(NativeSurfaceKind.ANDROID_NATIVE_WINDOW));
        }
    }

    /// Driver-independent provider.
    @NotNullByDefault
    private record Provider(GPUBackendKind kind) implements GPUBackendProvider {
        /// Reports the family name.
        @Override public String id() { return kind.name(); }
        /// No selection preference.
        @Override public int priority() { return 0; }
        /// Rejects unexpected probes.
        @Override public boolean isAvailable() {
            assertTrue(kind == GPUBackendKind.VULKAN || kind == GPUBackendKind.GLES3);
            return true;
        }
        /// Never opens a device.
        @Override public GPUBackend create() { throw new AssertionError(); }
    }

    /// Android discovery does not require a display server.
    @Test
    @org.junit.jupiter.api.parallel.ResourceLock(org.junit.jupiter.api.parallel.Resources.SYSTEM_PROPERTIES)
    void androidDiscovery() {
        String previous = System.getProperty("os.name", "");
        try {
            System.setProperty("os.name", "Android");
            var current = HostEnvironmentInfo.current();
            assertEquals("android", current.sessionType());
            assertEquals(Boolean.getBoolean("java.awt.headless"), current.headlessSession());
        } finally {
            System.setProperty("os.name", previous);
        }
    }
}
