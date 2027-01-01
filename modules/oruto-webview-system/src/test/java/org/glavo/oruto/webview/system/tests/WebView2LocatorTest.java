package org.glavo.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.webview.system.WebView2EngineProvider;
import org.glavo.oruto.webview.system.internal.WebView2Locator;
import java.lang.foreign.ValueLayout;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Synthetic Evergreen directory layouts and provider host-name matching.
@NotNullByDefault
class WebView2LocatorTest {
    /// Minimal host stub exposing only a backend name.
    @NotNullByDefault
    private record StubHost(String name) implements PlatformHost {
        /// Unused in availability checks.
        @Override public HostEventLoop eventLoop() { throw new UnsupportedOperationException(); }
        /// Unused in availability checks.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { throw new UnsupportedOperationException(); }
        /// Returns a constant timestamp.
        @Override public long nanoTime() { return 0L; }
        /// Nothing to release.
        @Override public void close() {}
    }

    /// Prefers the installed version and rejects missing architectures.
    @Test void layout(@TempDir Path root) throws Exception {
        var relative = Path.of("EBWebView/x64/EmbeddedBrowserWebView.dll");
        var direct = root.resolve(relative);
        var version = root.resolve("12.3").resolve(relative);
        assertNull(WebView2Locator.resolve(root, "12.3", "x64"));
        Files.createDirectories(direct.getParent());
        Files.createFile(direct);
        assertEquals(direct, WebView2Locator.resolve(root, "12.3", "x64"));
        Files.createDirectories(version.getParent());
        Files.createFile(version);
        assertEquals(version, WebView2Locator.resolve(root, "12.3", "x64"));
        assertNull(WebView2Locator.resolve(root, "12.3", "arm64"));
        assertNull(WebView2Locator.resolve(root, "../", "x64"));
    }

    /// WebView2 matches only the normalized lowercase {@code "win32"} host name.
    @Test void providerMatchesLowercaseWin32HostName() {
        var provider = new WebView2EngineProvider();
        assertFalse(provider.isAvailable(new StubHost("Win32")));
        boolean expected = ValueLayout.ADDRESS.byteSize() == 8 && WebView2Locator.locateRuntime() != null;
        assertEquals(expected, provider.isAvailable(new StubHost("win32")));
    }
}
