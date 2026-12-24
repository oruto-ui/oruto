package cloud.oruto.webview.system.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.webview.spi.WebViewEngineProvider;
import cloud.oruto.webview.system.internal.WebViewSystemMetadata;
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
                "META-INF/native-image/cloud.oruto/oruto-webview-system/reachability-metadata.json")) {
            assertNotNull(stream);
            assertEquals(WebViewSystemMetadata.metadata(), new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /// Providers can be enumerated on every platform.
    @Test void providers() {
        var ids = new HashSet<String>();
        for (var provider : ServiceLoader.load(WebViewEngineProvider.class)) ids.add(provider.id());
        assertTrue(ids.containsAll(Set.of("webview2", "wkwebview", "webkitgtk")));
    }
}
