package org.glavo.oruto.media.mpv;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.mpv.internal.MpvLibrary;
import org.glavo.oruto.media.mpv.internal.MpvMediaEngine;
import org.glavo.oruto.media.spi.MediaBackendProvider;
import org.glavo.oruto.media.spi.MediaEngine;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/// Desktop client for an externally installed libmpv. Enable native access for org.glavo.oruto.media.mpv.
@NotNullByDefault
@SuppressWarnings("exports")
public final class MpvMediaBackendProvider implements MediaBackendProvider {
    /// Application preference consulted on each discovery.
    private static final AtomicReference<@Nullable Path> CONFIGURED = new AtomicReference<>();
    /// Per-player overrides.
    private final MpvBackendOptions options;

    /// Does not probe or start a client during service discovery.
    public MpvMediaBackendProvider() { this(MpvBackendOptions.DEFAULT); }

    /// Stores a snapshot of trusted settings.
    private MpvMediaBackendProvider(MpvBackendOptions options) { this.options = Objects.requireNonNull(options); }

    /// Pins an installation directory or shared library file.
    public static MpvMediaBackendProvider at(Path libraryPath) {
        return withOptions(MpvBackendOptions.builder().libraryPath(Objects.requireNonNull(libraryPath)).build());
    }

    /// Creates a provider with per-player overrides.
    public static MpvMediaBackendProvider withOptions(MpvBackendOptions options) {
        return new MpvMediaBackendProvider(options);
    }

    /// Replaces the application preference for subsequent clients. Null restores system discovery.
    public static void configuredLibraryPath(@Nullable Path path) { CONFIGURED.set(path); }

    /// Current application preference.
    public static @Nullable Path configuredLibraryPath() { return CONFIGURED.get(); }

    /// Loads a trusted library for validation. Null uses the application preference, property, environment or OS.
    public static MpvProbeResult probe(@Nullable Path userPath) {
        return MpvLibrary.probe(userPath, CONFIGURED.get());
    }

    /// Stable service identifier.
    @Override public String id() { return "mpv"; }

    /// Native desktop preference.
    @Override public int priority() { return 200; }

    /// Software presentation with optional hardware-assisted decoding.
    @Override public MediaCapabilities capabilities() {
        return new MediaCapabilities(options.hardwareDecoding(), false, true, true, true, true, true);
    }

    /// Browser hosts never load the desktop library.
    @Override public boolean isAvailable(@Nullable PlatformHost host) {
        return (host == null || !("web".equals(host.name()) || "wasm".equals(host.name())))
                && probe(options.libraryPath()).isOk();
    }

    /// Files, URIs with headers and in-memory streams are supported.
    @Override public boolean supportsSource(MediaSource source) { return true; }

    /// Creates a client owning one worker and borrowing the supplied frame channel.
    @Override public MediaEngine create(MediaPlayerConfig config, ExternalSurfaceChannel channel,
                                        MediaEngineCallbacks callbacks, @Nullable PlatformHost host) {
        return new MpvMediaEngine(MpvLibrary.require(options.libraryPath(), CONFIGURED.get()), options,
                config, channel, callbacks);
    }
}
