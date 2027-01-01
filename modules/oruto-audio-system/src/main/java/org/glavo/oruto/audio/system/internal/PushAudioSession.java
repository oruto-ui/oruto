package org.glavo.oruto.audio.system.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared {@link AudioOutputSession} lifecycle guard, metadata, xrun counter, and silence-padding
/// block buffer helper for push-driven native audio backends (ALSA, PulseAudio, AAudio, CoreAudio, and WASAPI).
@NotNullByDefault
public abstract class PushAudioSession implements AudioOutputSession {
    /// Negotiated output format.
    private final AudioFormat format;
    /// Callback supplying interleaved PCM frames directly into a {@link MemorySegment}.
    private final AudioRenderCallback callback;
    /// Number of frames rendered per push block.
    private final int blockFrames;
    /// Negotiated share mode.
    private final AudioShareMode shareMode;
    /// Estimated output latency in nanoseconds.
    private final long latencyNanos;
    /// Dedicated arena owning {@link #blockSegment}, or {@code null} when the backend renders directly into driver memory.
    private final @Nullable Arena blockArena;
    /// Reusable off-heap block buffer sized for {@code blockFrames * format.bytesPerFrame()}, or {@link MemorySegment#NULL}.
    private final MemorySegment blockSegment;
    /// Whether the backend session is actively pumping audio.
    private final AtomicBoolean running = new AtomicBoolean(false);
    /// Idempotent close guard.
    private final AtomicBoolean closed = new AtomicBoolean(false);
    /// Cumulative underrun/overrun/error count.
    private final AtomicLong xrunCount = new AtomicLong(0L);

    /// Initializes shared state and allocates a single reusable off-heap block buffer.
    protected PushAudioSession(AudioFormat format, AudioRenderCallback callback, int blockFrames) {
        this(format, callback, blockFrames, AudioShareMode.SHARED, 0L, true);
    }

    /// Initializes shared state with explicit metadata and optional off-heap block buffer allocation.
    protected PushAudioSession(
            AudioFormat format,
            AudioRenderCallback callback,
            int blockFrames,
            AudioShareMode shareMode,
            long latencyNanos,
            boolean allocateBlockBuffer
    ) {
        this.format = Objects.requireNonNull(format, "format");
        this.callback = Objects.requireNonNull(callback, "callback");
        this.shareMode = Objects.requireNonNull(shareMode, "shareMode");
        if (blockFrames <= 0) {
            throw new IllegalArgumentException("blockFrames must be positive: " + blockFrames);
        }
        this.blockFrames = blockFrames;
        this.latencyNanos = latencyNanos;
        if (allocateBlockBuffer) {
            long bytes = Math.multiplyExact((long) blockFrames, (long) format.bytesPerFrame());
            this.blockArena = Arena.ofShared();
            this.blockSegment = this.blockArena.allocate(bytes, 16L);
        } else {
            this.blockArena = null;
            this.blockSegment = MemorySegment.NULL;
        }
    }

    /// Returns the negotiated output format.
    public final AudioFormat format() {
        return format;
    }

    @Override
    public final AudioFormat actualFormat() {
        return format;
    }

    @Override
    public final int actualBufferFrames() {
        return blockFrames;
    }

    @Override
    public final AudioShareMode actualShareMode() {
        return shareMode;
    }

    @Override
    public final long estimatedLatencyNanos() {
        return latencyNanos;
    }

    @Override
    public final boolean isExternallyDriven() {
        return true;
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
    @Override
    public final boolean isRunning() {
        return running.get() && !closed.get();
    }

    /// Returns whether the session has been permanently closed.
    public final boolean isClosed() {
        return closed.get();
    }

    @Override
    public final long xrunCount() {
        return xrunCount.get();
    }

    /// Increments the session's cumulative xrun count.
    protected final void incrementXrun() {
        xrunCount.incrementAndGet();
    }

    /// Updates the session's cumulative xrun count to a backend-reported snapshot.
    protected final void setXrunCount(long value) {
        xrunCount.set(Math.max(0L, value));
    }

    /// Atomically transitions {@code running} from {@code false} to {@code true} if not closed.
    protected final boolean markRunning() {
        return !closed.get() && running.compareAndSet(false, true);
    }

    /// Atomically transitions {@code running} from {@code true} to {@code false} if not closed.
    protected final boolean markStoppedIfRunning() {
        return !closed.get() && running.getAndSet(false);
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

    /// Releases the shared block arena (if allocated) after the backend worker thread has terminated.
    protected final void releaseBlockBuffer() {
        if (blockArena != null) {
            blockArena.close();
        }
    }

    /// Invokes the render callback directly against {@code target} without extra padding.
    protected final int renderFrames(MemorySegment target, int frameCount) {
        return callback.render(target, frameCount, format);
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
