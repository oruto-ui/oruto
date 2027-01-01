package org.glavo.oruto.media.system;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.*;
import org.glavo.oruto.media.system.internal.gst.GSTMediaEngine;
import org.glavo.oruto.media.system.internal.macos.AVFMediaEngine;
import org.glavo.oruto.media.system.internal.win32.MFMediaEngine;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.ValueLayout;
import java.util.Locale;
import java.util.Set;

/// Desktop playback using only system-installed frameworks and codecs.
@NotNullByDefault
public final class SystemMediaBackendProvider implements MediaBackendProvider {
    /// Platform selection never initializes a foreign framework on another OS.
    private static final String OS = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    /// Media Foundation uses a native device and CPU-readable staging textures.
    private static final boolean WINDOWS = OS.startsWith("windows");
    /// AVFoundation supports shared IOSurfaces.
    private static final boolean MAC = OS.startsWith("mac") || OS.startsWith("darwin");
    /// True on Android runtimes where desktop GStreamer is not supported.
    private static final boolean ANDROID = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT).contains("android")
            || System.getProperty("java.runtime.name", "").toLowerCase(Locale.ROOT).contains("android")
            || System.getProperty("java.vm.name", "").toLowerCase(Locale.ROOT).contains("dalvik");
    /// GStreamer platforms.
    private static final boolean GST = !ANDROID && (OS.startsWith("linux") || OS.startsWith("freebsd"));

    /// Creates a lazy service provider.
    public SystemMediaBackendProvider() {}

    /// Stable selector identifier.
    @Override public String id() { return "system"; }

    /// Ordered between libmpv and browser video.
    @Override public int priority() { return 150; }

    /// Platform-specific presentation and transport capabilities.
    @Override public MediaCapabilities capabilities() {
        return new MediaCapabilities(true, MAC, true, true, true, !WINDOWS, MAC);
    }

    /// Checks framework availability without starting a playback worker.
    @Override public boolean isAvailable(@Nullable PlatformHost host) {
        if (ValueLayout.ADDRESS.byteSize() != 8 || host != null && Set.of("web", "wasm", "tui").contains(host.name())) {
            return false;
        }
        try {
            return WINDOWS ? MFMediaEngine.available() : MAC ? AVFMediaEngine.available() : GST && GSTMediaEngine.available();
        } catch (LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    /// Unsupported URI headers are left for the next provider in the chain.
    @Override public boolean supportsSource(MediaSource source) {
        if (!(source instanceof MediaSource.URISource uri)) return true;
        @Nullable String scheme = uri.uri().getScheme();
        if (scheme == null || !Set.of("file", "http", "https").contains(scheme.toLowerCase(Locale.ROOT))) return false;
        if (WINDOWS && !uri.headers().isEmpty()) return false;
        return uri.headers().entrySet().stream().allMatch(e -> e.getKey().matches("[A-Za-z0-9-]+")
                && !e.getValue().contains("\r") && !e.getValue().contains("\n") && !e.getValue().contains("\0"));
    }

    /// Opens an independent session with the host's native playback stack.
    @Override public MediaEngine create(MediaPlayerConfig config, ExternalSurfaceChannel channel,
                                        MediaEngineCallbacks callbacks, @Nullable PlatformHost host) {
        if (!isAvailable(host)) throw new IllegalStateException("System media playback is unavailable");
        var caps = capabilities();
        if (WINDOWS) return new MFMediaEngine(config, channel, callbacks, caps).start();
        if (MAC) return new AVFMediaEngine(config, channel, callbacks, caps).start();
        return new GSTMediaEngine(config, channel, callbacks, caps).start();
    }
}
