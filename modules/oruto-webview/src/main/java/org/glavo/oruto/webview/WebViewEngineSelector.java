package org.glavo.oruto.webview;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.webview.spi.WebViewEngineProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/// Application policy for browser engine selection.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface WebViewEngineSelector {
    /// Returns engines to try in order until creation succeeds.
    @Unmodifiable List<WebViewEngineProvider> select(@Unmodifiable List<WebViewEngineProvider> available,
                                                    PlatformHost host, HostEnvironmentInfo env);
}
