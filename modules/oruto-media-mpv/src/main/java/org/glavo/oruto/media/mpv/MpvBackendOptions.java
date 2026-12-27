package org.glavo.oruto.media.mpv;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/// Per-player library and rendering settings. Supply only trusted library paths and mpv options.
@NotNullByDefault
@SuppressWarnings("exports")
public record MpvBackendOptions(@Nullable Path libraryPath, boolean hardwareDecoding,
                                int maxRenderWidth, int maxRenderHeight,
                                @Unmodifiable Map<String, String> extraMpvOptions) {
    /// Options controlling embedding, command execution, or player-owned state.
    private static final @Unmodifiable Set<String> RESERVED = Set.of("vo", "vid", "hwdec", "keep-open", "idle",
            "osc", "osd-level", "terminal", "config", "config-dir", "include", "profile", "ytdl", "load-scripts",
            "scripts", "script", "player-operation-mode", "pause", "volume", "mute", "speed", "loop", "loop-file",
            "http-header-fields", "wid", "force-window", "load-unsafe-playlists");

    /// Automatic discovery, hardware decoding when supported and uncapped output.
    public static final MpvBackendOptions DEFAULT = builder().build();

    /// Validates dimension caps and takes a defensive snapshot of extra options.
    public MpvBackendOptions {
        if (maxRenderWidth < 0 || maxRenderHeight < 0) throw new IllegalArgumentException("Negative render cap");
        extraMpvOptions = Map.copyOf(extraMpvOptions);
        extraMpvOptions.forEach((key, value) -> {
            if (!key.matches("[a-z0-9][a-z0-9-]*") || key.startsWith("no-") || key.startsWith("input-")
                    || key.startsWith("script") || key.startsWith("vo-") || RESERVED.contains(key)
                    || value.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Reserved or invalid mpv option: " + key);
            }
        });
    }

    /// Starts with the default preferences.
    public static Builder builder() { return new Builder(); }

    /// Mutable settings for one provider.
    @NotNullByDefault
    public static final class Builder {
        /// Library file or installation directory.
        private @Nullable Path path;
        /// Hardware decode preference.
        private boolean hardware = true;
        /// Maximum output width, or zero.
        private int width;
        /// Maximum output height, or zero.
        private int height;
        /// Additional options applied before initialization.
        private final Map<String, String> options = new HashMap<>();

        /// Starts with automatic discovery.
        private Builder() {}

        /// Overrides application and system search paths.
        public Builder libraryPath(@Nullable Path value) { path = value; return this; }

        /// Permits hardware decoding when also enabled by the player.
        public Builder hardwareDecoding(boolean value) { hardware = value; return this; }

        /// Limits raster width without changing the display aspect ratio.
        public Builder maxRenderWidth(int value) { width = value; return this; }

        /// Limits raster height without changing the display aspect ratio.
        public Builder maxRenderHeight(int value) { height = value; return this; }

        /// Replaces the extra options.
        public Builder extraMpvOptions(Map<String, String> values) {
            options.clear();
            options.putAll(values);
            return this;
        }

        /// Adds or replaces a single option.
        public Builder extraMpvOption(String key, String value) { options.put(key, value); return this; }

        /// Freezes these preferences.
        public MpvBackendOptions build() { return new MpvBackendOptions(path, hardware, width, height, options); }
    }
}
