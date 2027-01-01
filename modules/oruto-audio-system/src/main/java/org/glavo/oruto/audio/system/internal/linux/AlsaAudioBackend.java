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

/// ALSA (`libasound.so.2`) blocking push output backend supporting direct KMS/DRM console playback
/// and `hw:` exclusive hardware devices with automatic `-EPIPE` underrun recovery.
@NotNullByDefault
@SuppressWarnings("restricted")
final class AlsaAudioBackend {
    /// ALSA playback stream direction.
    private static final int SND_PCM_STREAM_PLAYBACK = 0;
    /// Interleaved read/write access mode.
    private static final int SND_PCM_ACCESS_RW_INTERLEAVED = 3;
    /// ALSA little-endian PCM format constants.
    private static final int SND_PCM_FORMAT_S16_LE = 2;
    private static final int SND_PCM_FORMAT_S24_3LE = 32;
    private static final int SND_PCM_FORMAT_S32_LE = 10;
    private static final int SND_PCM_FORMAT_FLOAT_LE = 14;
    /// POSIX `-EPIPE` indicating an ALSA buffer underrun.
    private static final long EPIPE = -32L;

    /// `libasound.so.2` lookup.
    private static final @Nullable SymbolLookup ALSA = loadOptional("libasound.so.2");
    /// Cached symbols.
    private static final MemorySegment PCM_OPEN = find(ALSA, "snd_pcm_open");
    private static final MemorySegment PCM_CLOSE = find(ALSA, "snd_pcm_close");
    private static final MemorySegment HW_PARAMS_MALLOC = find(ALSA, "snd_pcm_hw_params_malloc");
    private static final MemorySegment HW_PARAMS_FREE = find(ALSA, "snd_pcm_hw_params_free");
    private static final MemorySegment HW_PARAMS_ANY = find(ALSA, "snd_pcm_hw_params_any");
    private static final MemorySegment HW_PARAMS_SET_ACCESS = find(ALSA, "snd_pcm_hw_params_set_access");
    private static final MemorySegment HW_PARAMS_SET_FORMAT = find(ALSA, "snd_pcm_hw_params_set_format");
    private static final MemorySegment HW_PARAMS_SET_CHANNELS = find(ALSA, "snd_pcm_hw_params_set_channels");
    private static final MemorySegment HW_PARAMS_SET_RATE_NEAR = find(ALSA, "snd_pcm_hw_params_set_rate_near");
    private static final MemorySegment HW_PARAMS_SET_PERIOD_NEAR = find(ALSA, "snd_pcm_hw_params_set_period_size_near");
    private static final MemorySegment HW_PARAMS_SET_BUFFER_NEAR = find(ALSA, "snd_pcm_hw_params_set_buffer_size_near");
    private static final MemorySegment HW_PARAMS_GET_PERIOD = find(ALSA, "snd_pcm_hw_params_get_period_size");
    private static final MemorySegment HW_PARAMS_GET_BUFFER = find(ALSA, "snd_pcm_hw_params_get_buffer_size");
    private static final MemorySegment HW_PARAMS = find(ALSA, "snd_pcm_hw_params");
    private static final MemorySegment PCM_PREPARE = find(ALSA, "snd_pcm_prepare");
    private static final MemorySegment PCM_DROP = find(ALSA, "snd_pcm_drop");
    private static final MemorySegment PCM_WRITEI = find(ALSA, "snd_pcm_writei");
    private static final MemorySegment PCM_RECOVER = find(ALSA, "snd_pcm_recover");

    /// Utility class.
    private AlsaAudioBackend() {}

    /// Returns `true` when `libasound.so.2` exports the required symbols.
    static boolean isAvailable() {
        return !PCM_OPEN.equals(NULL)
                && !PCM_WRITEI.equals(NULL)
                && !HW_PARAMS.equals(NULL)
                && !PCM_CLOSE.equals(NULL);
    }

    /// Opens an ALSA PCM output session (`"default"` in shared mode or `"hw:0,0"` / explicit id in exclusive mode).
    static AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        if (!isAvailable()) {
            throw new IOException("ALSA library (libasound.so.2) is unavailable");
        }
        AudioFormat format = config.preferredFormat();
        int targetPeriod = config.resolvedBufferFrames(format.sampleRate());
        @Nullable String requestedId = config.deviceId();
        String deviceName = requestedId != null
                ? requestedId
                : (config.shareMode() == AudioShareMode.EXCLUSIVE ? "hw:0,0" : "default");

        Arena arena = Arena.ofShared();
        MemorySegment pcm = NULL;
        MemorySegment hwParams = NULL;
        boolean success = false;
        try {
            MemorySegment pcmOut = arena.allocate(ADDRESS);
            MemorySegment nameSeg = cString(deviceName, arena);
            checkAlsa(callIPPII(PCM_OPEN, pcmOut, nameSeg, SND_PCM_STREAM_PLAYBACK, 0), "snd_pcm_open(" + deviceName + ")");
            pcm = pcmOut.get(ADDRESS, 0);

            MemorySegment hwOut = arena.allocate(ADDRESS);
            checkAlsa(callIP(HW_PARAMS_MALLOC, hwOut), "snd_pcm_hw_params_malloc");
            hwParams = hwOut.get(ADDRESS, 0);

            checkAlsa(callIPP(HW_PARAMS_ANY, pcm, hwParams), "snd_pcm_hw_params_any");
            checkAlsa(callIPPI(HW_PARAMS_SET_ACCESS, pcm, hwParams, SND_PCM_ACCESS_RW_INTERLEAVED),
                    "snd_pcm_hw_params_set_access");
            checkAlsa(callIPPI(HW_PARAMS_SET_FORMAT, pcm, hwParams, toAlsaFormat(format.sampleFormat())),
                    "snd_pcm_hw_params_set_format");
            checkAlsa(callIPPI(HW_PARAMS_SET_CHANNELS, pcm, hwParams, format.channels()),
                    "snd_pcm_hw_params_set_channels");

            MemorySegment rateBuf = arena.allocateFrom(JAVA_INT, format.sampleRate());
            MemorySegment dirBuf = arena.allocate(JAVA_INT);
            checkAlsa(callIPPPP(HW_PARAMS_SET_RATE_NEAR, pcm, hwParams, rateBuf, dirBuf),
                    "snd_pcm_hw_params_set_rate_near");
            int actualRate = rateBuf.get(JAVA_INT, 0);

            MemorySegment periodBuf = arena.allocateFrom(JAVA_LONG, targetPeriod);
            checkAlsa(callIPPPP(HW_PARAMS_SET_PERIOD_NEAR, pcm, hwParams, periodBuf, dirBuf),
                    "snd_pcm_hw_params_set_period_size_near");

            MemorySegment bufferBuf = arena.allocateFrom(JAVA_LONG, targetPeriod * 2L);
            callIPPP(HW_PARAMS_SET_BUFFER_NEAR, pcm, hwParams, bufferBuf);

            checkAlsa(callIPP(HW_PARAMS, pcm, hwParams), "snd_pcm_hw_params");
            callIPPP(HW_PARAMS_GET_PERIOD, hwParams, periodBuf, dirBuf);
            callIPP(HW_PARAMS_GET_BUFFER, hwParams, bufferBuf);

            int actualPeriod = Math.max(1, (int) periodBuf.get(JAVA_LONG, 0));
            long actualBufferFrames = Math.max(actualPeriod, bufferBuf.get(JAVA_LONG, 0));
            AudioFormat actualFormat = new AudioFormat(actualRate, format.channels(), format.sampleFormat());
            long latencyNanos = Math.round((double) actualBufferFrames * 1_000_000_000.0 / actualRate);

            callVP(HW_PARAMS_FREE, hwParams);
            hwParams = NULL;

            success = true;
            return new AlsaSession(arena, pcm, actualFormat, actualPeriod, config.shareMode(), latencyNanos, callback);
        } finally {
            if (!hwParams.equals(NULL)) {
                callVP(HW_PARAMS_FREE, hwParams);
            }
            if (!success) {
                if (!pcm.equals(NULL)) {
                    callIP(PCM_CLOSE, pcm);
                }
                arena.close();
            }
        }
    }

    /// Maps [AudioSampleFormat] to ALSA little-endian format identifiers.
    private static int toAlsaFormat(AudioSampleFormat sampleFormat) {
        return switch (sampleFormat) {
            case FLOAT32 -> SND_PCM_FORMAT_FLOAT_LE;
            case INT16 -> SND_PCM_FORMAT_S16_LE;
            case INT24_PACKED -> SND_PCM_FORMAT_S24_3LE;
            case INT32 -> SND_PCM_FORMAT_S32_LE;
        };
    }

    /// Throws [IOException] for negative ALSA error codes.
    private static void checkAlsa(int code, String op) throws IOException {
        if (code < 0) {
            throw new IOException(op + " failed with ALSA error " + code);
        }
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

    /// Blocking push ALSA PCM session with `-EPIPE` recovery.
    @NotNullByDefault
    private static final class AlsaSession implements AudioOutputSession {
        /// Shared arena holding the reusable block buffer.
        private final Arena arena;
        /// Native `snd_pcm_t*` handle.
        private final MemorySegment pcm;
        /// Reusable block buffer.
        private final MemorySegment blockBuffer;
        /// Negotiated format.
        private final AudioFormat format;
        /// Negotiated period size in frames.
        private final int periodFrames;
        /// Requested share mode.
        private final AudioShareMode shareMode;
        /// Estimated output latency in nanoseconds.
        private final long latencyNanos;
        /// Render callback.
        private final AudioRenderCallback callback;
        /// Running state flag.
        private final AtomicBoolean running = new AtomicBoolean();
        /// Closed state flag.
        private final AtomicBoolean closed = new AtomicBoolean();
        /// Underrun/recovery counter.
        private final AtomicLong xrunCount = new AtomicLong();

        /// Initializes an ALSA playback session.
        AlsaSession(
                Arena arena,
                MemorySegment pcm,
                AudioFormat format,
                int periodFrames,
                AudioShareMode shareMode,
                long latencyNanos,
                AudioRenderCallback callback
        ) {
            this.arena = arena;
            this.pcm = pcm;
            this.format = format;
            this.periodFrames = periodFrames;
            this.blockBuffer = arena.allocate(format.bytesForFrames(periodFrames), 8);
            this.shareMode = shareMode;
            this.latencyNanos = latencyNanos;
            this.callback = callback;
        }

        @Override
        public AudioFormat actualFormat() {
            return format;
        }

        @Override
        public int actualBufferFrames() {
            return periodFrames;
        }

        @Override
        public AudioShareMode actualShareMode() {
            return shareMode;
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
            if (!closed.get() && running.compareAndSet(false, true)) {
                callIP(PCM_PREPARE, pcm);
            }
        }

        @Override
        public void stop() {
            if (!closed.get() && running.getAndSet(false)) {
                callIP(PCM_DROP, pcm);
            }
        }

        @Override
        public void pump() throws IOException {
            if (closed.get() || !running.get()) {
                return;
            }
            int rendered = callback.render(blockBuffer, periodFrames, format);
            long byteSize = blockBuffer.byteSize();
            if (rendered <= 0) {
                blockBuffer.fill((byte) 0);
            } else if (rendered < periodFrames) {
                long writtenBytes = (long) rendered * format.bytesPerFrame();
                blockBuffer.asSlice(writtenBytes, byteSize - writtenBytes).fill((byte) 0);
            }
            long framesWritten = callLPPL(PCM_WRITEI, pcm, blockBuffer, periodFrames);
            if (framesWritten == EPIPE) {
                xrunCount.incrementAndGet();
                callIP(PCM_PREPARE, pcm);
            } else if (framesWritten < 0L) {
                xrunCount.incrementAndGet();
                int recovered = callIPII(PCM_RECOVER, pcm, (int) framesWritten, 1);
                if (recovered < 0) {
                    throw new IOException("snd_pcm_writei failed with error " + framesWritten);
                }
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
            callIP(PCM_DROP, pcm);
            callIP(PCM_CLOSE, pcm);
            arena.close();
        }
    }
}
