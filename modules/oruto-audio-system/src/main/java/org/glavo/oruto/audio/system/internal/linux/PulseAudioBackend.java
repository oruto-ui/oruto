package org.glavo.oruto.audio.system.internal.linux;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioSampleFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.audio.system.internal.AudioCalls.*;

/// PulseAudio / PipeWire (`libpulse-simple.so.0`) blocking push output backend.
@NotNullByDefault
@SuppressWarnings("restricted")
final class PulseAudioBackend {
    /// PulseAudio playback stream direction (`PA_STREAM_PLAYBACK`).
    private static final int PA_STREAM_PLAYBACK = 1;
    /// PulseAudio sample format constants.
    private static final int PA_SAMPLE_S16LE = 3;
    private static final int PA_SAMPLE_FLOAT32LE = 5;
    private static final int PA_SAMPLE_S32LE = 7;
    private static final int PA_SAMPLE_S24LE = 9;

    /// `libpulse-simple.so.0` lookup.
    private static final @Nullable SymbolLookup PULSE = loadOptional("libpulse-simple.so.0");
    /// Cached symbols.
    private static final MemorySegment PA_SIMPLE_NEW = find(PULSE, "pa_simple_new");
    private static final MemorySegment PA_SIMPLE_WRITE = find(PULSE, "pa_simple_write");
    private static final MemorySegment PA_SIMPLE_DRAIN = find(PULSE, "pa_simple_drain");
    private static final MemorySegment PA_SIMPLE_FLUSH = find(PULSE, "pa_simple_flush");
    private static final MemorySegment PA_SIMPLE_GET_LATENCY = find(PULSE, "pa_simple_get_latency");
    private static final MemorySegment PA_SIMPLE_FREE = find(PULSE, "pa_simple_free");

    /// Utility class.
    private PulseAudioBackend() {}

    /// Returns `true` when `libpulse-simple.so.0` exports the required symbols.
    static boolean isAvailable() {
        return !PA_SIMPLE_NEW.equals(NULL)
                && !PA_SIMPLE_WRITE.equals(NULL)
                && !PA_SIMPLE_FREE.equals(NULL);
    }

    /// Opens a shared PulseAudio / PipeWire playback stream configured with `pa_buffer_attr`.
    static AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        if (!isAvailable()) {
            throw new IOException("PulseAudio simple library is unavailable");
        }
        AudioFormat format = config.preferredFormat();
        int bufferFrames = config.resolvedBufferFrames(format.sampleRate());
        Arena arena = Arena.ofShared();
        boolean success = false;
        try {
            MemorySegment spec = arena.allocate(12, 4);
            spec.set(JAVA_INT, 0, toPulseFormat(format.sampleFormat()));
            spec.set(JAVA_INT, 4, format.sampleRate());
            spec.set(JAVA_BYTE, 8, (byte) format.channels());

            int bytesPerPeriod = Math.toIntExact(format.bytesForFrames(bufferFrames));
            MemorySegment attr = arena.allocate(20, 4);
            attr.set(JAVA_INT, 0, -1); // maxlength (server default)
            attr.set(JAVA_INT, 4, bytesPerPeriod * 2); // tlength
            attr.set(JAVA_INT, 8, bytesPerPeriod); // prebuf
            attr.set(JAVA_INT, 12, bytesPerPeriod); // minreq
            attr.set(JAVA_INT, 16, -1); // fragsize (capture only)

            MemorySegment appName = cString("Oruto", arena);
            MemorySegment streamName = cString("Oruto Audio Output", arena);
            @Nullable String deviceId = config.deviceId();
            MemorySegment dev = (deviceId == null || deviceId.equals("default")) ? NULL : cString(deviceId, arena);
            MemorySegment errBuf = arena.allocate(JAVA_INT);

            MemorySegment handle = callPPPIPPPPP(PA_SIMPLE_NEW, NULL, appName, PA_STREAM_PLAYBACK,
                    dev, streamName, spec, NULL, attr, errBuf);
            if (handle.equals(NULL)) {
                throw new IOException("pa_simple_new failed with error " + errBuf.get(JAVA_INT, 0));
            }
            long latencyNanos = Math.round((double) bufferFrames * 2_000_000_000.0 / format.sampleRate());
            if (!PA_SIMPLE_GET_LATENCY.equals(NULL)) {
                long micros = callLPP(PA_SIMPLE_GET_LATENCY, handle, errBuf);
                if (micros > 0L) {
                    latencyNanos = micros * 1_000L;
                }
            }
            success = true;
            return new PulseSession(arena, handle, format, bufferFrames, latencyNanos, callback);
        } finally {
            if (!success) {
                arena.close();
            }
        }
    }

    /// Maps [AudioSampleFormat] to PulseAudio sample constants.
    private static int toPulseFormat(AudioSampleFormat sampleFormat) {
        return switch (sampleFormat) {
            case FLOAT32 -> PA_SAMPLE_FLOAT32LE;
            case INT16 -> PA_SAMPLE_S16LE;
            case INT24_PACKED -> PA_SAMPLE_S24LE;
            case INT32 -> PA_SAMPLE_S32LE;
        };
    }

    /// Allocates a null-terminated UTF-8 string in `arena`.
    private static MemorySegment cString(String value, Arena arena) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        MemorySegment seg = arena.allocate(bytes.length + 1L, 1);
        MemorySegment.copy(bytes, 0, seg, JAVA_BYTE, 0L, bytes.length);
        seg.set(JAVA_BYTE, bytes.length, (byte) 0);
        return seg;
    }

    /// Attempts to load a system shared library without throwing on absence.
    private static @Nullable SymbolLookup loadOptional(String name) {
        try {
            return tryLoad(name, Arena.global());
        } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) {
            return null;
        }
    }

    /// Finds an optional symbol or returns [MemorySegment#NULL].
    private static MemorySegment find(@Nullable SymbolLookup lookup, String name) {
        return lookup == null ? NULL : lookup.find(name).orElse(NULL);
    }

    /// Blocking push PulseAudio/PipeWire session.
    @NotNullByDefault
    private static final class PulseSession implements AudioOutputSession {
        /// Shared arena holding the reusable block buffer and error slot.
        private final Arena arena;
        /// Native `pa_simple*` handle.
        private final MemorySegment handle;
        /// Reusable block buffer.
        private final MemorySegment blockBuffer;
        /// Reusable error code slot.
        private final MemorySegment errBuf;
        /// Negotiated format.
        private final AudioFormat format;
        /// Negotiated period frames.
        private final int bufferFrames;
        /// Byte size of one period.
        private final long blockBytes;
        /// Estimated latency in nanoseconds.
        private final long latencyNanos;
        /// Render callback.
        private final AudioRenderCallback callback;
        /// Running state flag.
        private final AtomicBoolean running = new AtomicBoolean();
        /// Closed state flag.
        private final AtomicBoolean closed = new AtomicBoolean();
        /// Error/xrun counter.
        private final AtomicLong xrunCount = new AtomicLong();

        /// Initializes the PulseAudio session state.
        PulseSession(
                Arena arena,
                MemorySegment handle,
                AudioFormat format,
                int bufferFrames,
                long latencyNanos,
                AudioRenderCallback callback
        ) {
            this.arena = arena;
            this.handle = handle;
            this.format = format;
            this.bufferFrames = bufferFrames;
            this.blockBytes = format.bytesForFrames(bufferFrames);
            this.blockBuffer = arena.allocate(blockBytes, 8);
            this.errBuf = arena.allocate(JAVA_INT);
            this.latencyNanos = latencyNanos;
            this.callback = callback;
        }

        @Override
        public AudioFormat actualFormat() {
            return format;
        }

        @Override
        public int actualBufferFrames() {
            return bufferFrames;
        }

        @Override
        public AudioShareMode actualShareMode() {
            return AudioShareMode.SHARED;
        }

        @Override
        public long estimatedLatencyNanos() {
            return latencyNanos;
        }

        @Override
        public boolean isExternallyDriven() {
            return true;
        }

        @Override
        public void start() {
            if (!closed.get()) {
                running.set(true);
            }
        }

        @Override
        public void stop() {
            if (!closed.get() && running.getAndSet(false) && !PA_SIMPLE_FLUSH.equals(NULL)) {
                callIPP(PA_SIMPLE_FLUSH, handle, errBuf);
            }
        }

        @Override
        public void pump() throws IOException {
            if (closed.get() || !running.get()) {
                return;
            }
            int rendered = callback.render(blockBuffer, bufferFrames, format);
            if (rendered <= 0) {
                blockBuffer.fill((byte) 0);
            } else if (rendered < bufferFrames) {
                long writtenBytes = (long) rendered * format.bytesPerFrame();
                blockBuffer.asSlice(writtenBytes, blockBytes - writtenBytes).fill((byte) 0);
            }
            int rc = callIPPLP(PA_SIMPLE_WRITE, handle, blockBuffer, blockBytes, errBuf);
            if (rc < 0) {
                xrunCount.incrementAndGet();
                throw new IOException("pa_simple_write failed with error " + errBuf.get(JAVA_INT, 0));
            }
        }

        @Override
        public boolean isRunning() {
            return running.get() && !closed.get();
        }

        @Override
        public long xrunCount() {
            return xrunCount.get();
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            running.set(false);
            // Flush rather than blocking pa_simple_drain so shutdown completes promptly within AudioEngine's timeout.
            if (!PA_SIMPLE_FLUSH.equals(NULL)) {
                callIPP(PA_SIMPLE_FLUSH, handle, errBuf);
            }
            callVP(PA_SIMPLE_FREE, handle);
            arena.close();
        }
    }
}
