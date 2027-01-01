package org.glavo.oruto.audio;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;

/// Off-heap single-producer, single-consumer (SPSC) lock-free PCM ring buffer.
///
/// Uses [Arena#ofShared()] storage and [VarHandle] acquire/release ordering so read and write
/// operations allocate zero heap memory and never block.
@NotNullByDefault
public final class LockFreeAudioRingBuffer implements AutoCloseable {
    /// Acquire/release handle for [#readFrameIndex].
    private static final VarHandle READ_INDEX;
    /// Acquire/release handle for [#writeFrameIndex].
    private static final VarHandle WRITE_INDEX;
    /// Acquire/release handle for [#clearPending].
    private static final VarHandle CLEAR_PENDING;

    static {
        try {
            var lookup = MethodHandles.lookup();
            READ_INDEX = lookup.findVarHandle(LockFreeAudioRingBuffer.class, "readFrameIndex", long.class);
            WRITE_INDEX = lookup.findVarHandle(LockFreeAudioRingBuffer.class, "writeFrameIndex", long.class);
            CLEAR_PENDING = lookup.findVarHandle(LockFreeAudioRingBuffer.class, "clearPending", boolean.class);
        } catch (ReflectiveOperationException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    /// Off-heap arena owning [#storage].
    private final Arena arena;
    /// Interleaved frame storage sized to `capacityFrames * bytesPerFrame`.
    private final MemorySegment storage;
    /// Power-of-two capacity in frames.
    private final int capacityFrames;
    /// Bitmask equal to `capacityFrames - 1`.
    private final int frameMask;
    /// Interleaved channel count per frame.
    private final int channels;
    /// Encoding of samples stored in [#storage].
    private final AudioSampleFormat sampleFormat;
    /// Byte stride of one frame (`channels * sampleFormat.bytesPerSample()`).
    private final int bytesPerFrame;
    /// Idempotent close guard.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// Total frames consumed by the reader thread (monotonic).
    @SuppressWarnings("FieldMayBeFinal")
    private long readFrameIndex;
    /// Cache-line padding separating reader and writer cursors.
    @SuppressWarnings("unused")
    private long pad0, pad1, pad2, pad3, pad4, pad5, pad6;
    /// Total frames produced by the writer thread (monotonic).
    @SuppressWarnings("FieldMayBeFinal")
    private long writeFrameIndex;
    /// Signals a producer-requested flush to be executed safely by the consumer thread.
    @SuppressWarnings("FieldMayBeFinal")
    private boolean clearPending;

    /// Creates an SPSC ring buffer with an exact power-of-two frame capacity.
    public LockFreeAudioRingBuffer(int capacityFrames, int channels, AudioSampleFormat sampleFormat) {
        if (capacityFrames < 1 || Integer.bitCount(capacityFrames) != 1) {
            throw new IllegalArgumentException("capacityFrames must be a positive power of two: " + capacityFrames);
        }
        if (channels < AudioFormat.MIN_CHANNELS || channels > AudioFormat.MAX_CHANNELS) {
            throw new IllegalArgumentException("channels out of range: " + channels);
        }
        Objects.requireNonNull(sampleFormat, "sampleFormat");
        this.capacityFrames = capacityFrames;
        this.frameMask = capacityFrames - 1;
        this.channels = channels;
        this.sampleFormat = sampleFormat;
        this.bytesPerFrame = channels * sampleFormat.bytesPerSample();
        long totalBytes = (long) capacityFrames * bytesPerFrame;
        this.arena = Arena.ofShared();
        this.storage = arena.allocate(totalBytes, 8);
    }

    /// Creates an SPSC ring buffer rounded up to the next power-of-two capacity at least `minFrames`.
    public static LockFreeAudioRingBuffer ofAtLeast(int minFrames, int channels, AudioSampleFormat sampleFormat) {
        if (minFrames < 1) {
            throw new IllegalArgumentException("minFrames must be positive: " + minFrames);
        }
        int capacity = Integer.bitCount(minFrames) == 1 ? minFrames : Integer.highestOneBit(minFrames) << 1;
        if (capacity <= 0) {
            throw new IllegalArgumentException("minFrames exceeds power-of-two int limit: " + minFrames);
        }
        return new LockFreeAudioRingBuffer(capacity, channels, sampleFormat);
    }

    /// Returns the total frame capacity of this ring buffer.
    public int capacityFrames() {
        return capacityFrames;
    }

    /// Returns the interleaved channel count per frame.
    public int channels() {
        return channels;
    }

    /// Returns the sample encoding stored in this buffer.
    public AudioSampleFormat sampleFormat() {
        return sampleFormat;
    }

    /// Returns the byte stride of one frame.
    public int bytesPerFrame() {
        return bytesPerFrame;
    }

    /// Returns the number of frames currently readable without blocking.
    public int availableReadFrames() {
        if ((boolean) CLEAR_PENDING.getAcquire(this)) {
            return 0;
        }
        long write = (long) WRITE_INDEX.getAcquire(this);
        long read = (long) READ_INDEX.getAcquire(this);
        long available = write - read;
        if (available <= 0L) {
            return 0;
        }
        return available > capacityFrames ? capacityFrames : (int) available;
    }

    /// Returns the number of frames currently writable without blocking.
    public int availableWriteFrames() {
        long write = (long) WRITE_INDEX.getAcquire(this);
        long read = (long) READ_INDEX.getAcquire(this);
        long free = capacityFrames - (write - read);
        if (free <= 0L) {
            return 0;
        }
        return free > capacityFrames ? capacityFrames : (int) free;
    }

    /// Writes up to `frameCount` interleaved `float` frames into a [AudioSampleFormat#FLOAT32] ring buffer.
    ///
    /// @return number of frames written (`0..frameCount`)
    public int writeFloat(float[] samples, int floatOffset, int frameCount) {
        if (sampleFormat != AudioSampleFormat.FLOAT32) {
            throw new IllegalStateException("Expected FLOAT32 ring buffer, got " + sampleFormat);
        }
        if (frameCount <= 0) {
            return 0;
        }
        int requiredFloats = Math.multiplyExact(frameCount, channels);
        Objects.checkFromIndexSize(floatOffset, requiredFloats, samples.length);

        long write = (long) WRITE_INDEX.getOpaque(this);
        long read = (long) READ_INDEX.getAcquire(this);
        long free = capacityFrames - (write - read);
        int toWrite = (int) Math.min(frameCount, Math.max(0L, free));
        if (toWrite == 0) {
            return 0;
        }

        int startFrame = (int) (write & frameMask);
        int firstFrames = Math.min(toWrite, capacityFrames - startFrame);
        int firstFloats = firstFrames * channels;
        long firstByteOffset = (long) startFrame * bytesPerFrame;
        MemorySegment.copy(samples, floatOffset, storage, ValueLayout.JAVA_FLOAT_UNALIGNED, firstByteOffset, firstFloats);

        int secondFrames = toWrite - firstFrames;
        if (secondFrames > 0) {
            int secondFloats = secondFrames * channels;
            MemorySegment.copy(samples, floatOffset + firstFloats, storage, ValueLayout.JAVA_FLOAT_UNALIGNED, 0L, secondFloats);
        }

        WRITE_INDEX.setRelease(this, write + toWrite);
        return toWrite;
    }

    /// Reads up to `frameCount` interleaved `float` frames from a [AudioSampleFormat#FLOAT32] ring buffer.
    ///
    /// @return number of frames read (`0..frameCount`)
    public int readFloat(float[] destination, int floatOffset, int frameCount) {
        if (sampleFormat != AudioSampleFormat.FLOAT32) {
            throw new IllegalStateException("Expected FLOAT32 ring buffer, got " + sampleFormat);
        }
        if (frameCount <= 0) {
            return 0;
        }
        int requiredFloats = Math.multiplyExact(frameCount, channels);
        Objects.checkFromIndexSize(floatOffset, requiredFloats, destination.length);

        if (applyPendingClear()) {
            return 0;
        }

        long read = (long) READ_INDEX.getOpaque(this);
        long write = (long) WRITE_INDEX.getAcquire(this);
        long available = write - read;
        int toRead = (int) Math.min(frameCount, Math.max(0L, available));
        if (toRead == 0) {
            return 0;
        }

        int startFrame = (int) (read & frameMask);
        int firstFrames = Math.min(toRead, capacityFrames - startFrame);
        int firstFloats = firstFrames * channels;
        long firstByteOffset = (long) startFrame * bytesPerFrame;
        MemorySegment.copy(storage, ValueLayout.JAVA_FLOAT_UNALIGNED, firstByteOffset, destination, floatOffset, firstFloats);

        int secondFrames = toRead - firstFrames;
        if (secondFrames > 0) {
            int secondFloats = secondFrames * channels;
            MemorySegment.copy(storage, ValueLayout.JAVA_FLOAT_UNALIGNED, 0L, destination, floatOffset + firstFloats, secondFloats);
        }

        READ_INDEX.setRelease(this, read + toRead);
        return toRead;
    }

    /// Writes up to `frameCount` interleaved 16-bit integer frames into an [AudioSampleFormat#INT16] ring buffer.
    ///
    /// @return number of frames written (`0..frameCount`)
    public int writeInt16(short[] samples, int shortOffset, int frameCount) {
        if (sampleFormat != AudioSampleFormat.INT16) {
            throw new IllegalStateException("Expected INT16 ring buffer, got " + sampleFormat);
        }
        if (frameCount <= 0) {
            return 0;
        }
        int requiredShorts = Math.multiplyExact(frameCount, channels);
        Objects.checkFromIndexSize(shortOffset, requiredShorts, samples.length);

        long write = (long) WRITE_INDEX.getOpaque(this);
        long read = (long) READ_INDEX.getAcquire(this);
        long free = capacityFrames - (write - read);
        int toWrite = (int) Math.min(frameCount, Math.max(0L, free));
        if (toWrite == 0) {
            return 0;
        }

        int startFrame = (int) (write & frameMask);
        int firstFrames = Math.min(toWrite, capacityFrames - startFrame);
        int firstShorts = firstFrames * channels;
        long firstByteOffset = (long) startFrame * bytesPerFrame;
        MemorySegment.copy(samples, shortOffset, storage, ValueLayout.JAVA_SHORT_UNALIGNED, firstByteOffset, firstShorts);

        int secondFrames = toWrite - firstFrames;
        if (secondFrames > 0) {
            int secondShorts = secondFrames * channels;
            MemorySegment.copy(samples, shortOffset + firstShorts, storage, ValueLayout.JAVA_SHORT_UNALIGNED, 0L, secondShorts);
        }

        WRITE_INDEX.setRelease(this, write + toWrite);
        return toWrite;
    }

    /// Writes up to `frameCount` frames directly from `source` at byte offset `0`.
    ///
    /// @return number of frames written (`0..frameCount`)
    public int writeSegment(MemorySegment source, int frameCount) {
        return writeSegmentAt(source, 0L, frameCount);
    }

    /// Writes up to `frameCount` frames directly from `source` starting at `sourceByteOffset`.
    ///
    /// @return number of frames written (`0..frameCount`)
    public int writeSegmentAt(MemorySegment source, long sourceByteOffset, int frameCount) {
        if (frameCount <= 0) {
            return 0;
        }
        long requiredBytes = (long) frameCount * bytesPerFrame;
        if (sourceByteOffset < 0L || sourceByteOffset + requiredBytes > source.byteSize()) {
            throw new IndexOutOfBoundsException("source segment too small for " + frameCount + " frames at offset " + sourceByteOffset);
        }

        long write = (long) WRITE_INDEX.getOpaque(this);
        long read = (long) READ_INDEX.getAcquire(this);
        long free = capacityFrames - (write - read);
        int toWrite = (int) Math.min(frameCount, Math.max(0L, free));
        if (toWrite == 0) {
            return 0;
        }

        int startFrame = (int) (write & frameMask);
        int firstFrames = Math.min(toWrite, capacityFrames - startFrame);
        long firstBytes = (long) firstFrames * bytesPerFrame;
        long firstDstOffset = (long) startFrame * bytesPerFrame;
        MemorySegment.copy(source, sourceByteOffset, storage, firstDstOffset, firstBytes);

        int secondFrames = toWrite - firstFrames;
        if (secondFrames > 0) {
            long secondBytes = (long) secondFrames * bytesPerFrame;
            MemorySegment.copy(source, sourceByteOffset + firstBytes, storage, 0L, secondBytes);
        }

        WRITE_INDEX.setRelease(this, write + toWrite);
        return toWrite;
    }

    /// Reads up to `frameCount` frames directly into `destination` at byte offset `0`.
    ///
    /// @return number of frames read (`0..frameCount`)
    public int readSegment(MemorySegment destination, int frameCount) {
        return readSegmentAt(destination, 0L, frameCount);
    }

    /// Reads up to `frameCount` frames directly into `destination` starting at `destinationByteOffset`.
    ///
    /// @return number of frames read (`0..frameCount`)
    public int readSegmentAt(MemorySegment destination, long destinationByteOffset, int frameCount) {
        if (frameCount <= 0) {
            return 0;
        }
        long requiredBytes = (long) frameCount * bytesPerFrame;
        if (destinationByteOffset < 0L || destinationByteOffset + requiredBytes > destination.byteSize()) {
            throw new IndexOutOfBoundsException("destination segment too small for " + frameCount + " frames at offset " + destinationByteOffset);
        }

        if (applyPendingClear()) {
            return 0;
        }

        long read = (long) READ_INDEX.getOpaque(this);
        long write = (long) WRITE_INDEX.getAcquire(this);
        long available = write - read;
        int toRead = (int) Math.min(frameCount, Math.max(0L, available));
        if (toRead == 0) {
            return 0;
        }

        int startFrame = (int) (read & frameMask);
        int firstFrames = Math.min(toRead, capacityFrames - startFrame);
        long firstBytes = (long) firstFrames * bytesPerFrame;
        long firstSrcOffset = (long) startFrame * bytesPerFrame;
        MemorySegment.copy(storage, firstSrcOffset, destination, destinationByteOffset, firstBytes);

        int secondFrames = toRead - firstFrames;
        if (secondFrames > 0) {
            long secondBytes = (long) secondFrames * bytesPerFrame;
            MemorySegment.copy(storage, 0L, destination, destinationByteOffset + firstBytes, secondBytes);
        }

        READ_INDEX.setRelease(this, read + toRead);
        return toRead;
    }

    /// Immediately discards all readable frames.
    ///
    /// Intended for the consumer thread or when producer and consumer are quiescent.
    public void clear() {
        CLEAR_PENDING.setRelease(this, false);
        long write = (long) WRITE_INDEX.getAcquire(this);
        READ_INDEX.setRelease(this, write);
    }

    /// Requests a thread-safe SPSC flush executed by the consumer at the start of its next read.
    void requestClear() {
        CLEAR_PENDING.setRelease(this, true);
    }

    /// Consumes a pending producer flush request on the consumer thread.
    boolean applyPendingClear() {
        if ((boolean) CLEAR_PENDING.getAcquire(this)) {
            CLEAR_PENDING.setRelease(this, false);
            long write = (long) WRITE_INDEX.getAcquire(this);
            READ_INDEX.setRelease(this, write);
            return true;
        }
        return false;
    }

    /// Reads one normalized floating-point sample at a frame offset relative to the current read cursor.
    ///
    /// Caller must ensure `0 <= frameOffset < availableReadFrames()` on the consumer thread.
    float peekNormalizedSample(long absoluteFrameIndex, int channel) {
        int wrapped = (int) (absoluteFrameIndex & frameMask);
        long byteOffset = (long) wrapped * bytesPerFrame + (long) channel * sampleFormat.bytesPerSample();
        return switch (sampleFormat) {
            case FLOAT32 -> {
                float v = storage.get(ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset);
                yield Float.isFinite(v) ? v : 0f;
            }
            case INT16 -> storage.get(ValueLayout.JAVA_SHORT_UNALIGNED, byteOffset) / 32768f;
            case INT24_PACKED -> {
                int b0 = storage.get(ValueLayout.JAVA_BYTE, byteOffset) & 0xFF;
                int b1 = storage.get(ValueLayout.JAVA_BYTE, byteOffset + 1L) & 0xFF;
                int b2 = storage.get(ValueLayout.JAVA_BYTE, byteOffset + 2L);
                int packed = (b2 << 16) | (b1 << 8) | b0;
                yield packed / 8_388_608f;
            }
            case INT32 -> (float) (storage.get(ValueLayout.JAVA_INT_UNALIGNED, byteOffset) / 2_147_483_648.0);
        };
    }

    /// Returns the current consumer cursor for zero-allocation sample reads in [AudioMixer].
    long readCursorOpaque() {
        return (long) READ_INDEX.getOpaque(this);
    }

    /// Returns the current producer cursor with acquire ordering.
    long writeCursorAcquire() {
        return (long) WRITE_INDEX.getAcquire(this);
    }

    /// Advances the consumer cursor with release ordering after direct reads in [AudioMixer].
    void advanceReadCursor(long newReadCursor) {
        READ_INDEX.setRelease(this, newReadCursor);
    }

    /// Closes the backing off-heap [Arena] idempotently.
    ///
    /// Callers must ensure no producer or consumer thread is concurrently reading or writing.
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            arena.close();
        }
    }
}
