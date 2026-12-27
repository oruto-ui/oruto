package org.glavo.oruto.platform.web;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable limits and authentication policy for one browser endpoint.
/// Reusing a configuration also reuses its authentication token.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebServerConfig {
    /// Bound listener.
    private final WebListenAddress listenAddress;
    /// Whether credentials are mandatory.
    private final boolean requireAuthToken;
    /// Session secret when enabled.
    private final @Nullable String authToken;
    /// Additional allowed browser origins.
    private final @Unmodifiable Set<String> allowedOrigins;
    /// Window ownership policy.
    private final WebSessionMode sessionMode;
    /// UI scheduling for independent tabs.
    private final WebSessionThreading sessionThreading;
    /// Maximum number of simultaneous isolated sessions.
    private final int maxConcurrentSessions;
    /// Whether isolated UI threads use virtual threads.
    private final boolean useVirtualSessionThreads;
    /// Maximum request header bytes.
    private final int maxHttpHeaderBytes;
    /// Maximum incoming reassembled payload bytes.
    private final int maxWebSocketPayloadBytes;
    /// Maximum combined decoded bytes in a file selection or drop.
    private final int maxUploadBytes;
    /// Whether viewers may request remote command streams.
    private final boolean webGpuEnabled;
    /// Whether viewers may negotiate remote WebGL2 command streams.
    private final boolean webGl2Enabled;
    /// PNG compression effort.
    private final int pngCompressionLevel;
    /// Clipboard reply deadline.
    private final long clipboardReadTimeoutMillis;
    /// Optional Progressive Web App manifest, icons, and minimal Service Worker configuration.
    private final @Nullable WebPwaConfig pwa;

    /// Validates all limits before any socket is opened.
    private WebServerConfig(Builder b) {
        listenAddress = Objects.requireNonNull(b.listenAddress);
        requireAuthToken = b.requireAuthToken;
        authToken = !requireAuthToken ? null : b.authToken == null ? newToken() : b.authToken;
        if (authToken != null && !authToken.matches("[A-Za-z0-9._~-]+")) {
            throw new IllegalArgumentException("Use a nonempty URL-safe authentication token");
        }
        allowedOrigins = Set.copyOf(b.allowedOrigins);
        sessionMode = Objects.requireNonNull(b.sessionMode);
        sessionThreading = Objects.requireNonNull(b.sessionThreading);
        maxConcurrentSessions = b.maxConcurrentSessions;
        if (maxConcurrentSessions < 1) throw new IllegalArgumentException("Invalid session limit");
        useVirtualSessionThreads = b.useVirtualSessionThreads;
        maxHttpHeaderBytes = b.maxHttpHeaderBytes;
        maxWebSocketPayloadBytes = b.maxWebSocketPayloadBytes;
        maxUploadBytes = b.maxUploadBytes;
        webGpuEnabled = b.webGpuEnabled;
        webGl2Enabled = b.webGl2Enabled != null ? b.webGl2Enabled : b.webGpuEnabled;
        if (maxUploadBytes < 1) throw new IllegalArgumentException("Invalid upload limit");
        pngCompressionLevel = b.pngCompressionLevel;
        clipboardReadTimeoutMillis = b.clipboardReadTimeoutMillis;
        pwa = b.pwa;
        if (maxHttpHeaderBytes < 1 || maxWebSocketPayloadBytes < 1 || pngCompressionLevel < 0
                || pngCompressionLevel > 9 || clipboardReadTimeoutMillis < 1) {
            throw new IllegalArgumentException("Invalid server limits");
        }
    }

    /// Generates 256 bits of entropy safe for cookies and URLs.
    static String newToken() {
        var bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /// Authenticated, ephemeral loopback endpoint.
    public static WebServerConfig defaults() { return builder().build(); }

    /// Starts with secure defaults.
    public static Builder builder() { return new Builder(); }

    /// Listener address.
    public WebListenAddress listenAddress() { return listenAddress; }

    /// Whether authentication is required.
    public boolean requireAuthToken() { return requireAuthToken; }

    /// Authentication secret, absent when disabled.
    public @Nullable String authToken() { return authToken; }

    /// Explicit origin exceptions.
    public @Unmodifiable Set<String> allowedOrigins() { return allowedOrigins; }

    /// Session ownership policy.
    public WebSessionMode sessionMode() { return sessionMode; }

    /// UI scheduling for independent tabs.
    public WebSessionThreading sessionThreading() { return sessionThreading; }

    /// Maximum simultaneous isolated sessions, including startup and teardown.
    public int maxConcurrentSessions() { return maxConcurrentSessions; }

    /// Whether isolated tabs run on virtual threads.
    public boolean useVirtualSessionThreads() { return useVirtualSessionThreads; }

    /// Whether each new tab owns an isolated platform host.
    public boolean isolatedSessions() {
        return sessionMode == WebSessionMode.PER_TAB_INDEPENDENT
                && sessionThreading == WebSessionThreading.PER_SESSION_THREAD;
    }

    /// HTTP header byte limit.
    public int maxHttpHeaderBytes() { return maxHttpHeaderBytes; }

    /// Incoming message byte limit.
    public int maxWebSocketPayloadBytes() { return maxWebSocketPayloadBytes; }

    /// Maximum combined decoded bytes per upload, also subject to WebSocket limits.
    public int maxUploadBytes() { return maxUploadBytes; }

    /// Allows the browser to probe and advertise WebGPU.
    public boolean webGpuEnabled() { return webGpuEnabled; }

    /// Allows the browser to probe and advertise WebGL2.
    public boolean webGl2Enabled() { return webGl2Enabled; }

    /// PNG compression level.
    public int pngCompressionLevel() { return pngCompressionLevel; }

    /// Clipboard request timeout in milliseconds.
    public long clipboardReadTimeoutMillis() { return clipboardReadTimeoutMillis; }

    /// Optional Progressive Web App configuration, or null when disabled.
    public @Nullable WebPwaConfig pwa() { return pwa; }

    /// Configures endpoint, connection limits and session behavior.
    @NotNullByDefault
    public static final class Builder {
        /// Starts with an authenticated loopback listener.
        public Builder() {}

        /// Local endpoint.
        private WebListenAddress listenAddress = new WebListenAddress.Tcp();

        /// Selects the local endpoint.
        public Builder listenAddress(WebListenAddress value) {
            listenAddress = value;
            return this;
        }

        /// Authentication policy.
        private boolean requireAuthToken = true;

        /// Enables or explicitly disables authentication.
        public Builder requireAuthToken(boolean value) {
            requireAuthToken = value;
            return this;
        }

        /// Optional predefined secret.
        private @Nullable String authToken;

        /// Overrides automatic token generation.
        public Builder authToken(@Nullable String value) {
            authToken = value;
            return this;
        }

        /// Explicit origin allowlist.
        private @Unmodifiable Set<String> allowedOrigins = Set.of();

        /// Permits additional exact origins.
        public Builder allowedOrigins(Set<String> value) {
            allowedOrigins = Set.copyOf(value);
            return this;
        }

        /// Session policy.
        private WebSessionMode sessionMode = WebSessionMode.MIRROR_SINGLE_WINDOW;

        /// Selects ownership of the primary surface.
        public Builder sessionMode(WebSessionMode value) {
            sessionMode = value;
            return this;
        }

        /// Independent tabs share the platform loop by default.
        private WebSessionThreading sessionThreading = WebSessionThreading.SHARED_LOOP;
        /// Isolated sessions admitted concurrently.
        private int maxConcurrentSessions = 256;
        /// Virtual UI workers park without retaining a platform thread.
        private boolean useVirtualSessionThreads = true;

        /// Selects the UI scheduling policy for independent tabs.
        public Builder sessionThreading(WebSessionThreading threading) {
            sessionThreading = Objects.requireNonNull(threading);
            return this;
        }

        /// Bounds the number of live isolated sessions to a positive value.
        public Builder maxConcurrentSessions(int max) {
            maxConcurrentSessions = max;
            return this;
        }

        /// Selects virtual or platform threads for isolated UI loops.
        public Builder useVirtualSessionThreads(boolean virtualThreads) {
            useVirtualSessionThreads = virtualThreads;
            return this;
        }

        /// HTTP header limit.
        private int maxHttpHeaderBytes = 16 * 1024;

        /// Sets the maximum request size.
        public Builder maxHttpHeaderBytes(int value) {
            maxHttpHeaderBytes = value;
            return this;
        }

        /// Reassembled payload limit.
        private int maxWebSocketPayloadBytes = 6 * 1024 * 1024;

        /// File selection and drop budget before Base64 encoding.
        private int maxUploadBytes = 4 * 1024 * 1024;
        /// Negotiation is enabled unless the application forces raster mode.
        private boolean webGpuEnabled = true;
        /// Optional explicit override for WebGL2 negotiation; follows `webGpuEnabled` when unset.
        private @Nullable Boolean webGl2Enabled;

        /// Disables adapter creation for software-only applications.
        public Builder webGpuEnabled(boolean value) {
            webGpuEnabled = value;
            return this;
        }

        /// Explicitly enables or disables WebGL2 negotiation independently of WebGPU.
        public Builder webGl2Enabled(boolean value) {
            webGl2Enabled = value;
            return this;
        }

        /// Sets the aggregate file byte limit for one upload.
        public Builder maxUploadBytes(int value) {
            maxUploadBytes = value;
            return this;
        }

        /// Limits each reassembled WebSocket message.
        public Builder maxWebSocketPayloadBytes(int value) {
            maxWebSocketPayloadBytes = value;
            return this;
        }

        /// PNG effort.
        private int pngCompressionLevel = 1;

        /// Selects PNG compression from zero to nine.
        public Builder pngCompressionLevel(int value) {
            pngCompressionLevel = value;
            return this;
        }

        /// Clipboard timeout.
        private long clipboardReadTimeoutMillis = 2_000;
        /// Optional Progressive Web App configuration.
        private @Nullable WebPwaConfig pwa;

        /// Sets the clipboard timeout in milliseconds.
        public Builder clipboardReadTimeoutMillis(long value) {
            clipboardReadTimeoutMillis = value;
            return this;
        }

        /// Enables or disables optional installable Progressive Web App support.
        public Builder pwa(@Nullable WebPwaConfig value) {
            pwa = value;
            return this;
        }

        /// Freezes settings and generates the secret if needed.
        public WebServerConfig build() { return new WebServerConfig(this); }
    }
}
