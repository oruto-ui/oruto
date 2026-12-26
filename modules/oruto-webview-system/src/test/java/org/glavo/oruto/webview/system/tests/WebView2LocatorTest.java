package org.glavo.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.system.internal.WebView2Locator;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Synthetic Evergreen directory layouts.
@NotNullByDefault
class WebView2LocatorTest {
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
}
