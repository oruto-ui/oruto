package org.glavo.oruto.media;

import org.glavo.oruto.media.spi.MediaBackendProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Provider selection and initial playback preferences.
@SuppressWarnings("exports")
@NotNullByDefault
public record MediaPlayerConfig(@Nullable String preferredBackendId, @Nullable MediaBackendProvider explicitProvider,
                                boolean hardwareDecoding, boolean autoPlay, boolean looping, boolean muted,
                                float initialVolume, float initialPlaybackRate, boolean pauseWhenHidden) {
    /// Automatic selection with manual playback and full volume.
    public static final MediaPlayerConfig DEFAULT = builder().build();

    /// Rejects invalid initial volume and speed.
    public MediaPlayerConfig {
        if (!(initialVolume >= 0 && initialVolume <= 1)) throw new IllegalArgumentException("Invalid volume");
        checkRate(initialPlaybackRate);
    }

    /// Requires a finite, positive playback multiplier.
    static void checkRate(float rate) {
        if (!Float.isFinite(rate) || rate <= 0) throw new IllegalArgumentException("Invalid playback rate");
    }

    /// Starts with the default preferences.
    public static Builder builder() { return new Builder(); }

    /// Mutable preferences for creating immutable configurations.
    @NotNullByDefault
    public static final class Builder {
        /// Starts with automatic provider selection.
        private Builder() {}

        /// Preferred provider identifier, or null for automatic selection.
        private @Nullable String preferredBackendId;
        /// Explicit provider bypassing discovery and the preferred identifier.
        private @Nullable MediaBackendProvider explicitProvider;
        /// Requests hardware decoding where supported.
        private boolean hardwareDecoding = true;
        /// Requests playback as soon as a source is prepared.
        private boolean autoPlay;
        /// Restarts playback at the end of the source.
        private boolean looping;
        /// Initial audio mute state.
        private boolean muted;
        /// Initial volume in the inclusive range from zero to one.
        private float initialVolume = 1f;
        /// Initial positive playback speed multiplier.
        private float initialPlaybackRate = 1f;
        /// Allows video views to pause playback when unmounted.
        private boolean pauseWhenHidden = true;

        /// Preferred provider identifier, or null for automatic selection.
        public Builder preferredBackendId(@Nullable String value) {
            preferredBackendId = value;
            return this;
        }

        /// Explicit provider bypassing discovery and the preferred identifier.
        public Builder explicitProvider(@Nullable MediaBackendProvider value) {
            explicitProvider = value;
            return this;
        }

        /// Requests hardware decoding where supported.
        public Builder hardwareDecoding(boolean value) {
            hardwareDecoding = value;
            return this;
        }

        /// Requests playback as soon as a source is prepared.
        public Builder autoPlay(boolean value) {
            autoPlay = value;
            return this;
        }

        /// Restarts playback at the end of the source.
        public Builder looping(boolean value) {
            looping = value;
            return this;
        }

        /// Initial audio mute state.
        public Builder muted(boolean value) {
            muted = value;
            return this;
        }

        /// Initial volume in the inclusive range from zero to one.
        public Builder initialVolume(float value) {
            initialVolume = value;
            return this;
        }

        /// Initial positive playback speed multiplier.
        public Builder initialPlaybackRate(float value) {
            initialPlaybackRate = value;
            return this;
        }

        /// Allows video views to pause playback when unmounted.
        public Builder pauseWhenHidden(boolean value) {
            pauseWhenHidden = value;
            return this;
        }

        /// Validates and snapshots the preferences.
        public MediaPlayerConfig build() {
            return new MediaPlayerConfig(preferredBackendId, explicitProvider, hardwareDecoding, autoPlay, looping,
                    muted, initialVolume, initialPlaybackRate, pauseWhenHidden);
        }
    }
}
