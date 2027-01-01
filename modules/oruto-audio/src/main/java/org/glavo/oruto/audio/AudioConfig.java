package org.glavo.oruto.audio;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Configuration used when opening an [AudioEngine] session.
///
/// @param deviceId optional backend device identifier, or `null` for the system default output
/// @param preferredFormat desired PCM sample rate, channel count, and sample format
/// @param latencyMode latency versus power target used when `explicitBufferFrames` is `0`
/// @param shareMode shared mixer or exclusive hardware mode request
/// @param explicitBufferFrames explicit buffer period in frames (`16..65_536`), or `0` to derive from `latencyMode`
/// @param maxVoices maximum simultaneous [AudioClip] voices pre-allocated by the mixer (`1..1024`)
/// @param idleSuspendDelay silence duration before auto-suspending hardware output; [Duration#ZERO] disables auto-suspend
/// @param preferredBackendId optional backend provider id (for example `"system"` or `"null"`), or `null` for automatic selection
@NotNullByDefault
public record AudioConfig(
        @Nullable String deviceId,
        AudioFormat preferredFormat,
        AudioLatencyMode latencyMode,
        AudioShareMode shareMode,
        int explicitBufferFrames,
        int maxVoices,
        Duration idleSuspendDelay,
        @Nullable String preferredBackendId
) {
    /// Default auto-suspend silence window.
    public static final Duration DEFAULT_IDLE_SUSPEND_DELAY = Duration.ofSeconds(2);
    /// Default pre-allocated voice count.
    public static final int DEFAULT_MAX_VOICES = 32;

    /// Validates configuration constraints.
    public AudioConfig {
        Objects.requireNonNull(preferredFormat, "preferredFormat");
        Objects.requireNonNull(latencyMode, "latencyMode");
        Objects.requireNonNull(shareMode, "shareMode");
        Objects.requireNonNull(idleSuspendDelay, "idleSuspendDelay");
        if (explicitBufferFrames != 0 && (explicitBufferFrames < 16 || explicitBufferFrames > 65_536)) {
            throw new IllegalArgumentException(
                    "explicitBufferFrames must be 0 or within [16, 65536]: " + explicitBufferFrames);
        }
        if (maxVoices < 1 || maxVoices > 1024) {
            throw new IllegalArgumentException("maxVoices out of range [1, 1024]: " + maxVoices);
        }
        if (idleSuspendDelay.isNegative()) {
            throw new IllegalArgumentException("idleSuspendDelay must not be negative: " + idleSuspendDelay);
        }
        if (deviceId != null && deviceId.isBlank()) {
            throw new IllegalArgumentException("deviceId must be null or non-blank");
        }
        if (preferredBackendId != null && preferredBackendId.isBlank()) {
            throw new IllegalArgumentException("preferredBackendId must be null or non-blank");
        }
    }

    /// Returns the balanced default desktop configuration (`48 kHz` stereo float, interactive, shared, `2 s` idle suspend).
    public static AudioConfig defaults() {
        return new AudioConfig(
                null,
                AudioFormat.STEREO_48K_FLOAT,
                AudioLatencyMode.INTERACTIVE,
                AudioShareMode.SHARED,
                0,
                DEFAULT_MAX_VOICES,
                DEFAULT_IDLE_SUSPEND_DELAY,
                null
        );
    }

    /// Creates a mutable builder initialized with [#defaults()].
    public static Builder builder() {
        return new Builder();
    }

    /// Resolves the target buffer period in frames for `sampleRate`.
    public int resolvedBufferFrames(int sampleRate) {
        return explicitBufferFrames > 0 ? explicitBufferFrames : latencyMode.targetBufferFrames(sampleRate);
    }

    /// Fluent builder for [AudioConfig].
    @NotNullByDefault
    public static final class Builder {
        /// Optional device identifier.
        private @Nullable String deviceId;
        /// Desired output PCM format.
        private AudioFormat preferredFormat = AudioFormat.STEREO_48K_FLOAT;
        /// Target latency profile.
        private AudioLatencyMode latencyMode = AudioLatencyMode.INTERACTIVE;
        /// Shared or exclusive hardware mode.
        private AudioShareMode shareMode = AudioShareMode.SHARED;
        /// Explicit frame override, or `0` to use `latencyMode`.
        private int explicitBufferFrames;
        /// Pre-allocated voice limit.
        private int maxVoices = DEFAULT_MAX_VOICES;
        /// Idle silence duration before suspending output.
        private Duration idleSuspendDelay = DEFAULT_IDLE_SUSPEND_DELAY;
        /// Optional explicit backend identifier.
        private @Nullable String preferredBackendId;

        /// Creates a builder with default settings.
        Builder() {}

        /// Selects a specific output device id, or `null` for the system default.
        public Builder deviceId(@Nullable String deviceId) {
            this.deviceId = deviceId;
            return this;
        }

        /// Sets the preferred PCM output format.
        public Builder preferredFormat(AudioFormat preferredFormat) {
            this.preferredFormat = Objects.requireNonNull(preferredFormat, "preferredFormat");
            return this;
        }

        /// Sets the target latency profile.
        public Builder latencyMode(AudioLatencyMode latencyMode) {
            this.latencyMode = Objects.requireNonNull(latencyMode, "latencyMode");
            return this;
        }

        /// Sets shared or exclusive share mode.
        public Builder shareMode(AudioShareMode shareMode) {
            this.shareMode = Objects.requireNonNull(shareMode, "shareMode");
            return this;
        }

        /// Overrides the buffer period in frames (`0` restores derivation from `latencyMode`).
        public Builder explicitBufferFrames(int explicitBufferFrames) {
            this.explicitBufferFrames = explicitBufferFrames;
            return this;
        }

        /// Sets the maximum pre-allocated voice slots.
        public Builder maxVoices(int maxVoices) {
            this.maxVoices = maxVoices;
            return this;
        }

        /// Sets the silence window before hardware auto-suspend (`Duration.ZERO` disables it).
        public Builder idleSuspendDelay(Duration idleSuspendDelay) {
            this.idleSuspendDelay = Objects.requireNonNull(idleSuspendDelay, "idleSuspendDelay");
            return this;
        }

        /// Selects a specific [org.glavo.oruto.audio.spi.AudioBackendProvider#id()].
        public Builder preferredBackendId(@Nullable String preferredBackendId) {
            this.preferredBackendId = preferredBackendId;
            return this;
        }

        /// Builds an immutable validated [AudioConfig].
        public AudioConfig build() {
            return new AudioConfig(
                    deviceId,
                    preferredFormat,
                    latencyMode,
                    shareMode,
                    explicitBufferFrames,
                    maxVoices,
                    idleSuspendDelay,
                    preferredBackendId
            );
        }
    }
}
