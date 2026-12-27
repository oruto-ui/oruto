package org.glavo.oruto.webview;

import org.jetbrains.annotations.*;
import java.nio.file.Path;
import java.util.List;

/// Engine creation preferences. Native adapters may support a subset.
@NotNullByDefault
@SuppressWarnings("exports")
public record WebViewConfig(@Nullable String initialUrl,
                            @Nullable String initialHtml,
                            @Nullable String baseUrl,
                            @Nullable Path userDataDir,
                            boolean incognito,
                            boolean transparentBackground,
                            boolean devToolsEnabled,
                            String preferredEngineId,
                            WebViewPopupPolicy popupPolicy,
                            @Nullable String userAgent,
                            @Unmodifiable List<String> engineFallbackOrder,
                            @Nullable WebViewEngineSelector engineSelector) {
    /// Preserves the original single-provider preferences.
    public WebViewConfig(@Nullable String initialUrl,
                         @Nullable String initialHtml,
                         @Nullable String baseUrl,
                         @Nullable Path userDataDir,
                         boolean incognito,
                         boolean transparentBackground,
                         boolean devToolsEnabled,
                         String preferredEngineId,
                         WebViewPopupPolicy popupPolicy,
                         @Nullable String userAgent) {
        this(initialUrl, initialHtml, baseUrl, userDataDir, incognito, transparentBackground,
                devToolsEnabled, preferredEngineId, popupPolicy, userAgent, List.of(), null);
    }

    /// Forbids conflicting initial documents.
    public WebViewConfig {
        engineFallbackOrder = List.copyOf(engineFallbackOrder);
        java.util.Objects.requireNonNull(preferredEngineId);
        java.util.Objects.requireNonNull(popupPolicy);
        if (initialUrl != null && initialHtml != null) throw new IllegalArgumentException("Multiple initial documents");
    }
    /// Starts with automatic provider selection and blocked popups.
    public static Builder builder() { return new Builder(); }
    /// Mutable creation preferences.
    @NotNullByDefault
    public static final class Builder {
        /// Ordered provider identifiers.
        private @Unmodifiable List<String> engineFallbackOrder = List.of();
        /// Application selection policy.
        private @Nullable WebViewEngineSelector engineSelector;

        /// Tries the supplied identifiers in order, skipping unavailable providers.
        public Builder engineFallbackOrder(List<String> ids) {
            engineFallbackOrder = List.copyOf(ids);
            return this;
        }

        /// Tries the supplied identifiers in order.
        public Builder engineFallbackOrder(String @Unmodifiable ... ids) {
            return engineFallbackOrder(List.of(ids));
        }

        /// Overrides identifier-based selection.
        public Builder engineSelector(@Nullable WebViewEngineSelector selector) {
            engineSelector = selector;
            return this;
        }

        /// Starts empty.
        public Builder() {}
        /// Initial navigation.
        private @Nullable String initialUrl = null;
        /// Initial navigation.
        public Builder initialUrl(@Nullable String value) { initialUrl = value; return this; }
        /// Inline document.
        private @Nullable String initialHtml = null;
        /// Inline document.
        public Builder initialHtml(@Nullable String value) { initialHtml = value; return this; }
        /// Resolution base.
        private @Nullable String baseUrl = null;
        /// Resolution base.
        public Builder baseUrl(@Nullable String value) { baseUrl = value; return this; }
        /// Profile directory.
        private @Nullable Path userDataDir = null;
        /// Profile directory.
        public Builder userDataDir(@Nullable Path value) { userDataDir = value; return this; }
        /// Private session.
        private boolean incognito = false;
        /// Private session.
        public Builder incognito(boolean value) { incognito = value; return this; }
        /// Transparent background.
        private boolean transparentBackground = false;
        /// Transparent background.
        public Builder transparentBackground(boolean value) { transparentBackground = value; return this; }
        /// Developer tools.
        private boolean devToolsEnabled = false;
        /// Developer tools.
        public Builder devToolsEnabled(boolean value) { devToolsEnabled = value; return this; }
        /// Provider selection.
        private String preferredEngineId = "auto";
        /// Provider selection.
        public Builder preferredEngineId(String value) { preferredEngineId = value; return this; }
        /// Popup handling.
        private WebViewPopupPolicy popupPolicy = WebViewPopupPolicy.BLOCK;
        /// Popup handling.
        public Builder popupPolicy(WebViewPopupPolicy value) { popupPolicy = value; return this; }
        /// User agent override.
        private @Nullable String userAgent = null;
        /// User agent override.
        public Builder userAgent(@Nullable String value) { userAgent = value; return this; }
        /// Freezes this configuration.
        public WebViewConfig build() {
            return new WebViewConfig(initialUrl, initialHtml, baseUrl, userDataDir, incognito, transparentBackground,
                    devToolsEnabled, preferredEngineId, popupPolicy, userAgent, engineFallbackOrder, engineSelector);
        }
    }
}
