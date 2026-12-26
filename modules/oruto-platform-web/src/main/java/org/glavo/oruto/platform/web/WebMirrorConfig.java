package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.*;
import java.util.*;

/// Credentials are generated independently for each configuration.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebMirrorConfig {
    /// Browser transport and observation policy.
    private final WebServerConfig server;
    /// Absent when remote input is prohibited.
    private final @Nullable String control;
    /// Whether controllers can propose new geometry.
    private final boolean resize;

    /// Validates both roles before binding a listener.
    private WebMirrorConfig(Builder builder) {
        server = builder.server.build();
        resize = builder.resize;
        control = !builder.interactive ? null : builder.control == null ? WebServerConfig.newToken() : builder.control;
        if (control != null && (!control.matches("[A-Za-z0-9._~-]+") || control.equals(observeToken())))
            throw new IllegalArgumentException("Expected distinct URL-safe mirror credentials");
    }

    /// Starts with loopback and generated credentials.
    public static Builder builder() { return new Builder(); }
    /// Enables both roles with native geometry authority.
    public static WebMirrorConfig defaults() { return builder().build(); }
    /// Transport policy shared by all mirror surfaces.
    WebServerConfig server() { return server; }
    /// Read-only navigation credential.
    public String observeToken() { return Objects.requireNonNull(server.authToken()); }
    /// Controller credential, if enabled.
    public @Nullable String controlToken() { return control; }
    /// Whether a controller can authenticate.
    public boolean allowInteractive() { return control != null; }
    /// Whether a controller may send metrics.
    public boolean allowRemoteResize() { return resize; }
    /// Requested local binding.
    public WebListenAddress listenAddress() { return server.listenAddress(); }
    /// Whether the browser can negotiate GPU rendering.
    public boolean webGpuEnabled() { return server.webGpuEnabled(); }
    /// Whether the browser can negotiate WebGL2 rendering.
    public boolean webGl2Enabled() { return server.webGl2Enabled(); }
    /// Explicitly trusted browser origins.
    public @Unmodifiable Set<String> allowedOrigins() { return server.allowedOrigins(); }
    /// Compression level of raster updates.
    public int pngCompressionLevel() { return server.pngCompressionLevel(); }
    /// Maximum request header size in bytes.
    public int maxHttpHeaderBytes() { return server.maxHttpHeaderBytes(); }
    /// Maximum reassembled input size in bytes.
    public int maxWebSocketPayloadBytes() { return server.maxWebSocketPayloadBytes(); }

    /// Mirrors always require authentication and an approved origin.
    @NotNullByDefault
    public static final class Builder {
        /// Transport limits and authentication defaults.
        private final WebServerConfig.Builder server = WebServerConfig.builder().requireAuthToken(true);
        /// Optional explicit control token.
        private @Nullable String control;
        /// Input and resize permissions.
        private boolean interactive = true, resize;

        /// Creates a loopback configuration.
        public Builder() {}
        /// Sets the read-only URL credential.
        public Builder observeToken(String token) { server.authToken(token); return this; }
        /// Overrides the generated control token.
        public Builder controlToken(@Nullable String token) { control = token; return this; }
        /// Disabling interaction discards the control token.
        public Builder allowInteractive(boolean value) { interactive = value; return this; }
        /// Allows controllers to submit viewport dimensions.
        public Builder allowRemoteResize(boolean value) { resize = value; return this; }
        /// Selects the TCP or Unix listener.
        public Builder listenAddress(WebListenAddress value) { server.listenAddress(value); return this; }
        /// Adds trusted origins to the local origin.
        public Builder allowedOrigins(Set<String> value) { server.allowedOrigins(value); return this; }
        /// Enables WebGPU negotiation.
        public Builder webGpuEnabled(boolean value) { server.webGpuEnabled(value); return this; }
        /// Enables or disables WebGL2 negotiation independently of WebGPU.
        public Builder webGl2Enabled(boolean value) { server.webGl2Enabled(value); return this; }
        /// Selects PNG compression effort.
        public Builder pngCompressionLevel(int value) { server.pngCompressionLevel(value); return this; }
        /// Limits HTTP request headers.
        public Builder maxHttpHeaderBytes(int value) { server.maxHttpHeaderBytes(value); return this; }
        /// Limits inbound messages after reassembly.
        public Builder maxWebSocketPayloadBytes(int value) { server.maxWebSocketPayloadBytes(value); return this; }
        /// Validates and snapshots this policy.
        public WebMirrorConfig build() { return new WebMirrorConfig(this); }
    }
}
