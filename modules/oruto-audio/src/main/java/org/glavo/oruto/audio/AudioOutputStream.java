package org.glavo.oruto.audio;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;

/// Direct low-latency PCM push stream backed by an off-heap [LockFreeAudioRingBuffer].
@NotNullByDefault
public final class AudioOutputStream implements AutoCloseable {
    /// Owning mixer managing the stream slot.
    private final AudioMixer mixer;
    /// Assigned stream slot index in [#mixer].
    private final int slotIndex;
    /// Stream PCM format.
    private final AudioFormat format;
    /// Backing off-heap SPSC ring buffer.
    private final LockFreeAudioRingBuffer ringBuffer;
    /// Wakes the owning [AudioEngine] if auto-suspended when new frames are written.
    private final Runnable wakeEngine;
    /// Idempotent close guard.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// Attaches a stream wrapper around an already-registered ring buffer slot.
    AudioOutputStream(
            AudioMixer mixer,
            int slotIndex,
            AudioFormat format,
            LockFreeAudioRingBuffer ringBuffer,
            Runnable wakeEngine
    ) {
        this.mixer = mixer;
        this.slotIndex = slotIndex;
        this.format = format;
        this.ringBuffer = ringBuffer;
        this.wakeEngine = wakeEngine;
    }

    /// Returns the PCM format expected by this stream.
    public AudioFormat format() {
        return format;
    }

    /// Returns the number of frames currently buffered and waiting to be rendered.
    public int bufferedFrames() {
        return closed.get() ? 0 : ringBuffer.availableReadFrames();
    }

    /// Returns the ring buffer frame capacity.
    public int capacityFrames() {
        return ringBuffer.capacityFrames();
    }

    /// Writes up to `frameCount` interleaved float frames into this stream without blocking.
    ///
    /// @return number of frames written (`0..frameCount`)
    public int write(float[] samples, int floatOffset, int frameCount) {
        Objects.requireNonNull(samples, "samples");
        if (closed.get() || frameCount <= 0) {
            return 0;
        }
        int written = ringBuffer.writeFloat(samples, floatOffset, frameCount);
        if (written > 0) {
            mixer.markActivity();
            wakeEngine.run();
        }
        return written;
    }

    /// Writes up to `frameCount` interleaved 16-bit integer frames into this stream without blocking.
    ///
    /// @return number of frames written (`0..frameCount`)
    public int write(short[] samples, int shortOffset, int frameCount) {
        Objects.requireNonNull(samples, "samples");
        if (closed.get() || frameCount <= 0) {
            return 0;
        }
        int written = ringBuffer.writeInt16(samples, shortOffset, frameCount);
        if (written > 0) {
            mixer.markActivity();
            wakeEngine.run();
        }
        return written;
    }

    /// Zero-copy write of up to `frameCount` frames directly from `segment` into the off-heap ring buffer.
    ///
    /// @return number of frames written (`0..frameCount`)
    public int write(MemorySegment segment, int frameCount) {
        Objects.requireNonNull(segment, "segment");
        if (closed.get() || frameCount <= 0) {
            return 0;
        }
        int written = ringBuffer.writeSegment(segment, frameCount);
        if (written > 0) {
            mixer.markActivity();
            wakeEngine.run();
        }
        return written;
    }

    /// Adjusts this stream's gain multiplier (clamped to `[0, 4]`).
    public void setVolume(float volume) {
        if (!closed.get()) {
            mixer.setStreamVolume(slotIndex, volume);
        }
    }

    /// Requests a lock-free discard of all currently buffered frames on the next audio block.
    public void flush() {
        if (!closed.get()) {
            ringBuffer.requestClear();
        }
    }

    /// Detaches this stream from the mixer and schedules safe release of its off-heap buffer.
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            mixer.detachStream(slotIndex);
        }
    }
}
