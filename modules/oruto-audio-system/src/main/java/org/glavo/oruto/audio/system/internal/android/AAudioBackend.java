package org.glavo.oruto.audio.system.internal.android;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioLatencyMode;
import org.glavo.oruto.audio.AudioSampleFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.audio.system.internal.AudioCalls.*;

/// Android API 26+ `libaaudio.so` blocking push backend supporting low-latency and exclusive modes.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class AAudioBackend {
    /// Output stream direction (`AAUDIO_DIRECTION_OUTPUT`).
    private static final int AAUDIO_DIRECTION_OUTPUT = 0;
    /// AAudio PCM formats.
    private static final int AAUDIO_FORMAT_PCM_I16 = 1;
    private static final int AAUDIO_FORMAT_PCM_FLOAT = 2;
    /// AAudio performance modes.
    private static final int AAUDIO_PERFORMANCE_MODE_NONE = 10;
    private static final int AAUDIO_PERFORMANCE_MODE_POWER_SAVING = 11;
    private static final int AAUDIO_PERFORMANCE_MODE_LOW_LATENCY = 12;
    /// AAudio sharing modes.
    private static final int AAUDIO_SHARING_MODE_EXCLUSIVE = 0;
    private static final int AAUDIO_SHARING_MODE_SHARED = 1;
    /// Write wait timeout (50 ms).
    private static final long WRITE_TIMEOUT_NANOS = 50_000_000L;

    /// `libaaudio.so` lookup.
    private static final @Nullable SymbolLookup AAUDIO = loadOptional("libaaudio.so");
    /// Cached symbols.
    private static final MemorySegment CREATE_BUILDER = find(AAUDIO, "AAudio_createStreamBuilder");
    private static final MemorySegment SET_DEVICE_ID = find(AAUDIO, "AAudioStreamBuilder_setDeviceId");
    private static final MemorySegment SET_DIRECTION = find(AAUDIO, "AAudioStreamBuilder_setDirection");
    private static final MemorySegment SET_FORMAT = find(AAUDIO, "AAudioStreamBuilder_setFormat");
    private static final MemorySegment SET_SAMPLE_RATE = find(AAUDIO, "AAudioStreamBuilder_setSampleRate");
    private static final MemorySegment SET_CHANNELS = find(AAUDIO, "AAudioStreamBuilder_setChannelCount");
    private static final MemorySegment SET_PERF_MODE = find(AAUDIO, "AAudioStreamBuilder_setPerformanceMode");
    private static final MemorySegment SET_SHARING_MODE = find(AAUDIO, "AAudioStreamBuilder_setSharingMode");
    private static final MemorySegment SET_BUFFER_CAP = find(AAUDIO, "AAudioStreamBuilder_setBufferCapacityInFrames");
    private static final MemorySegment OPEN_STREAM = find(AAUDIO, "AAudioStreamBuilder_openStream");
    private static final MemorySegment DELETE_BUILDER = find(AAUDIO, "AAudioStreamBuilder_delete");
    private static final MemorySegment GET_SAMPLE_RATE = find(AAUDIO, "AAudioStream_getSampleRate");
    private static final MemorySegment GET_CHANNELS = find(AAUDIO, "AAudioStream_getChannelCount");
    private static final MemorySegment GET_FORMAT = find(AAUDIO, "AAudioStream_getFormat");
    private static final MemorySegment GET_FRAMES_PER_BURST = find(AAUDIO, "AAudioStream_getFramesPerBurst");
    private static final MemorySegment GET_BUFFER_SIZE = find(AAUDIO, "AAudioStream_getBufferSizeInFrames");
    private static final MemorySegment GET_XRUN_COUNT = find(AAUDIO, "AAudioStream_getXRunCount");
    private static final MemorySegment REQUEST_START = find(AAUDIO, "AAudioStream_requestStart");
    private static final MemorySegment REQUEST_STOP = find(AAUDIO, "AAudioStream_requestStop");
    private static final MemorySegment WRITE = find(AAUDIO, "AAudioStream_write");
    private static final MemorySegment CLOSE = find(AAUDIO, "AAudioStream_close");

    /// Utility class.
    private AAudioBackend() {}

    /// Returns `true` when `libaaudio.so` exposes the required API 26+ entry points.
    public static boolean isAvailable() {
        return !CREATE_BUILDER.equals(NULL)
                && !OPEN_STREAM.equals(NULL)
                && !WRITE.equals(NULL)
                && !CLOSE.equals(NULL);
    }

    /// Returns the default Android AAudio output descriptor.
    public static @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        if (!isAvailable()) {
            return List.of();
        }
        return List.of(new AudioDeviceInfo(
                "default",
                "Android AAudio Default Output",
                true,
                AudioFormat.STEREO_48K_FLOAT,
                64,
                4096,
                true
        ));
    }

    /// Opens an AAudio blocking push stream configured from `config`.
    public static AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        if (!isAvailable()) {
            throw new IOException("Android AAudio (libaaudio.so) is unavailable");
        }
        AudioFormat requested = config.preferredFormat();
        Arena arena = Arena.ofShared();
        MemorySegment builder = NULL;
        MemorySegment stream = NULL;
        boolean success = false;
        try {
            MemorySegment ptrOut = arena.allocate(ADDRESS);
            checkStatus(callIP(CREATE_BUILDER, ptrOut), "AAudio_createStreamBuilder");
            builder = ptrOut.get(ADDRESS, 0);

            callVPI(SET_DIRECTION, builder, AAUDIO_DIRECTION_OUTPUT);
            callVPI(SET_SAMPLE_RATE, builder, requested.sampleRate());
            callVPI(SET_CHANNELS, builder, requested.channels());
            callVPI(SET_FORMAT, builder, requested.sampleFormat() == AudioSampleFormat.INT16
                    ? AAUDIO_FORMAT_PCM_I16 : AAUDIO_FORMAT_PCM_FLOAT);
            callVPI(SET_PERF_MODE, builder, toPerfMode(config.latencyMode()));
            callVPI(SET_SHARING_MODE, builder, config.shareMode() == AudioShareMode.EXCLUSIVE
                    ? AAUDIO_SHARING_MODE_EXCLUSIVE : AAUDIO_SHARING_MODE_SHARED);
            callVPI(SET_BUFFER_CAP, builder, config.resolvedBufferFrames(requested.sampleRate()) * 2);

            @Nullable String deviceId = config.deviceId();
            if (deviceId != null && !deviceId.equals("default")) {
                try {
                    callVPI(SET_DEVICE_ID, builder, Integer.parseInt(deviceId));
                } catch (NumberFormatException ignored) {
                    // Use default routing if device id is non-numeric.
                }
            }

            checkStatus(callIPP(OPEN_STREAM, builder, ptrOut), "AAudioStreamBuilder_openStream");
            stream = ptrOut.get(ADDRESS, 0);

            int actualRate = callIP(GET_SAMPLE_RATE, stream);
            int actualChannels = callIP(GET_CHANNELS, stream);
            int rawFormat = callIP(GET_FORMAT, stream);
            AudioSampleFormat actualSampleFormat = rawFormat == AAUDIO_FORMAT_PCM_I16
                    ? AudioSampleFormat.INT16 : AudioSampleFormat.FLOAT32;
            AudioFormat actualFormat = new AudioFormat(actualRate, actualChannels, actualSampleFormat);
            int burstFrames = Math.max(64, callIP(GET_FRAMES_PER_BURST, stream));
            int bufferFrames = Math.max(burstFrames, callIP(GET_BUFFER_SIZE, stream));
            long latencyNanos = Math.round((double) bufferFrames * 1_000_000_000.0 / actualRate);

            success = true;
            return new AAudioSession(arena, stream, actualFormat, burstFrames, config.shareMode(), latencyNanos, callback);
        } finally {
            if (!builder.equals(NULL)) {
                callIP(DELETE_BUILDER, builder);
            }
            if (!success) {
                if (!stream.equals(NULL)) {
                    callIP(CLOSE, stream);
                }
                arena.close();
            }
        }
    }

    /// Maps [AudioLatencyMode] to AAudio performance mode constants.
    private static int toPerfMode(AudioLatencyMode mode) {
        return switch (mode) {
            case ULTRA_LOW, LOW_LATENCY -> AAUDIO_PERFORMANCE_MODE_LOW_LATENCY;
            case POWER_SAVING -> AAUDIO_PERFORMANCE_MODE_POWER_SAVING;
            case INTERACTIVE -> AAUDIO_PERFORMANCE_MODE_NONE;
        };
    }

    /// Throws [IOException] for negative AAudio status codes.
    private static void checkStatus(int status, String op) throws IOException {
        if (status < 0) {
            throw new IOException(op + " failed with status " + status);
        }
    }

    /// Loads an optional shared library without throwing on non-Android platforms.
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

    /// Blocking push AAudio session.
    @NotNullByDefault
    private static final class AAudioSession extends org.glavo.oruto.audio.system.internal.PushAudioSession {
        /// Shared arena owning backend resources.
        private final Arena arena;
        /// Native `AAudioStream*` pointer.
        private final MemorySegment stream;

        /// Initializes the AAudio session state.
        AAudioSession(
                Arena arena,
                MemorySegment stream,
                AudioFormat format,
                int burstFrames,
                AudioShareMode shareMode,
                long latencyNanos,
                AudioRenderCallback callback
        ) {
            super(format, callback, burstFrames, shareMode, latencyNanos, true);
            this.arena = arena;
            this.stream = stream;
        }

        @Override
        public void start() {
            if (markRunning()) {
                callIP(REQUEST_START, stream);
            }
        }

        @Override
        public void stop() {
            if (markStoppedIfRunning()) {
                callIP(REQUEST_STOP, stream);
            }
        }

        @Override
        public void pump() throws IOException {
            if (!isRunning()) {
                return;
            }
            int frames = renderBlockWithSilencePadding(blockFrames());
            int result = callIPPIL(WRITE, stream, blockSegment(), frames, WRITE_TIMEOUT_NANOS);
            // Snapshot xrun count on the audio thread during pump() to avoid close() TOCTOU UAF.
            setXrunCount(callIP(GET_XRUN_COUNT, stream));
            if (result < 0) {
                throw new IOException("AAudioStream_write failed with status " + result);
            }
        }

        @Override
        public void close() {
            if (!markClosed()) {
                return;
            }
            callIP(REQUEST_STOP, stream);
            callIP(CLOSE, stream);
            releaseBlockBuffer();
            arena.close();
        }
    }
}
