package org.glavo.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.webview.spi.WebViewEngineProvider;
import org.glavo.oruto.webview.system.internal.WebViewSystemMetadata;
import org.glavo.oruto.webview.system.internal.WKWebViewEngine;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies service discovery without initializing any desktop framework.
@NotNullByDefault
class WebViewSystemMetadataTest {
    /// Checks exact native-image ABI declarations.
    @Test void metadata() throws Exception {
        try (var stream = WebViewSystemMetadata.class.getModule().getResourceAsStream(
                "META-INF/native-image/org.glavo.oruto/oruto-webview-system/reachability-metadata.json")) {
            assertNotNull(stream);
            assertEquals(WebViewSystemMetadata.metadata(), new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /// Providers can be enumerated on every platform.
    @Test void providers() {
        var ids = new HashSet<String>();
        for (var provider : ServiceLoader.load(WebViewEngineProvider.class)) ids.add(provider.id());
        assertTrue(ids.containsAll(Set.of("webview2", "webview2-osr", "wkwebview", "webkitgtk")));
    }

    /// Optional WebKit discovery must not register Objective-C callbacks on unsupported hosts.
    @Test void webKitProbe() {
        if (System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("mac")) return;
        assertFalse(WKWebViewEngine.isAvailable());
        assertFalse(WKWebViewEngine.supportsPrivateBrowsing());
        assertFalse(WKWebViewEngine.supportsCustomSchemes());
        assertFalse(WKWebViewEngine.isAvailable());
    }
}
