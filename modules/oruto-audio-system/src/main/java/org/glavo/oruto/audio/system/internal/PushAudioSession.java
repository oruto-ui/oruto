package org.glavo.oruto.audio.system.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared lifecycle guard and silence-padding block buffer helper for push-driven native audio backends
/// (ALSA, PulseAudio, AAudio, CoreAudio, and WASAPI).
@NotNullByDefault
public abstract class PushAudioSession implements AutoCloseable {
    /// Negotiated output format.
    private final AudioFormat format;
    /// Callback supplying interleaved PCM frames directly into a {@link MemorySegment}.
    private final AudioRenderCallback callback;
    /// Number of frames rendered per push block.
    private final int blockFrames;
    /// Dedicated arena owning {@link #blockSegment}.
    private final Arena blockArena;
    /// Reusable off-heap block buffer sized for {@code blockFrames * format.bytesPerFrame()}.
    private final MemorySegment blockSegment;
    /// Whether the backend session is actively pumping audio.
    private final AtomicBoolean running = new AtomicBoolean(false);
    /// Idempotent close guard.
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /// Initializes the shared session state and allocates a single reusable off-heap block buffer.
    protected PushAudioSession(AudioFormat format, AudioRenderCallback callback, int blockFrames) {
        this.format = Objects.requireNonNull(format, "format");
        this.callback = Objects.requireNonNull(callback, "callback");
        if (blockFrames <= 0) {
            throw new IllegalArgumentException("blockFrames must be positive: " + blockFrames);
        }
        this.blockFrames = blockFrames;
        long bytes = Math.multiplyExact((long) blockFrames, (long) format.bytesPerFrame());
        this.blockArena = Arena.ofShared();
        this.blockSegment = this.blockArena.allocate(bytes, 16L);
    }

    /// Returns the negotiated output format.
    public final AudioFormat format() {
        return format;
    }

    /// Returns the configured push block frame count.
    protected final int blockFrames() {
        return blockFrames;
    }

    /// Returns the reusable off-heap block buffer.
    protected final MemorySegment blockSegment() {
        return blockSegment;
    }

    /// Returns whether the session is currently running.
    public final boolean isRunning() {
        return running.get() && !closed.get();
    }

    /// Returns whether the session has been permanently closed.
    public final boolean isClosed() {
        return closed.get();
    }

    /// Atomically transitions {@code running} from {@code false} to {@code true} if not closed.
    protected final boolean markRunning() {
        return !closed.get() && running.compareAndSet(false, true);
    }

    /// Marks the session as stopped.
    protected final void markStopped() {
        running.set(false);
    }

    /// Atomically marks the session as closed and stopped, returning {@code true} only on the first close.
    protected final boolean markClosed() {
        running.set(false);
        return closed.compareAndSet(false, true);
    }

    /// Releases the shared block arena after the backend worker thread has terminated.
    protected final void releaseBlockBuffer() {
        blockArena.close();
    }

    /// Pulls up to {@code frameCount} frames into {@link #blockSegment()} and zero-pads any short read
    /// with silence so native buffers never replay stale audio samples.
    protected final int renderBlockWithSilencePadding(int frameCount) {
        int clamped = Math.min(Math.max(0, frameCount), blockFrames);
        if (clamped == 0) return 0;
        int produced = Math.min(clamped, Math.max(0, callback.render(blockSegment, clamped, format)));
        if (produced < clamped) {
            long frameBytes = format.bytesPerFrame();
            long start = produced * frameBytes;
            long remaining = (clamped - produced) * frameBytes;
            blockSegment.asSlice(start, remaining).fill((byte) 0);
        }
        return clamped;
    }

    /// Releases backend resources idempotently without throwing checked exceptions.
    @Override
    public abstract void close();
}
