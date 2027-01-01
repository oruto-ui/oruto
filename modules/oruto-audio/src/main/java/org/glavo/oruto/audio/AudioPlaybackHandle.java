package org.glavo.oruto.audio;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Lightweight handle controlling one active [AudioClip] voice inside an [AudioEngine].
@NotNullByDefault
public final class AudioPlaybackHandle {
    /// Owning mixer instance.
    private final AudioMixer mixer;
    /// Voice slot index, or `-1` when no slot was available.
    private final int slotIndex;
    /// Unique generation id identifying this playback instance.
    private final long generation;
    /// Local stop marker so [#isPlaying()] immediately reflects explicit [#stop()] calls.
    private volatile boolean stopped;

    /// Creates a handle referencing a claimed voice slot.
    AudioPlaybackHandle(AudioMixer mixer, int slotIndex, long generation) {
        this.mixer = mixer;
        this.slotIndex = slotIndex;
        this.generation = generation;
    }

    /// Returns an inert handle representing a dropped playback request (for example when all voices are busy).
    static AudioPlaybackHandle inactive(AudioMixer mixer) {
        return new AudioPlaybackHandle(mixer, -1, 0L);
    }

    /// Returns the unique monotonic playback identifier (`0` if inactive).
    public long id() {
        return generation;
    }

    /// Returns `true` if this voice is still active and has not been stopped or completed.
    public boolean isPlaying() {
        return !stopped && mixer.isPlaying(slotIndex, generation);
    }

    /// Updates this voice's gain multiplier (clamped to `[0, 4]`).
    public void setVolume(float volume) {
        if (!stopped) {
            mixer.setVoiceVolume(slotIndex, generation, volume);
        }
    }

    /// Updates this voice's stereo pan position in `[-1.0, 1.0]`.
    public void setPan(float pan) {
        if (!stopped) {
            mixer.setVoicePan(slotIndex, generation, pan);
        }
    }

    /// Stops this voice on the next audio block.
    public void stop() {
        if (!stopped) {
            stopped = true;
            mixer.stopVoice(slotIndex, generation);
        }
    }

    /// Linearly ramps this voice's gain to zero over `duration` and then releases the slot.
    public void fadeOut(Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (!stopped) {
            mixer.fadeOutVoice(slotIndex, generation, duration);
        }
    }
}
