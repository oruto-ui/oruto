package org.glavo.oruto.audio.system.internal.macos;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.glavo.oruto.audio.LockFreeAudioRingBuffer;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.audio.system.internal.AudioCalls.*;

/// macOS `AudioToolbox.framework` `AudioQueue` backend using a 3-buffer queue backed by an off-heap
/// [LockFreeAudioRingBuffer] with a `Throwable`-guarded zero-allocation upcall stub.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class CoreAudioBackend {
    /// FourCC `'lpcm'` format identifier.
    private static final int K_AUDIO_FORMAT_LINEAR_PCM = 0x6C70636D;
    /// Linear PCM format flags (`kAudioFormatFlagIsFloat`, `kAudioFormatFlagIsSignedInteger`, `kAudioFormatFlagIsPacked`).
    private static final int FLAG_IS_FLOAT = 1 << 0;
    private static final int FLAG_IS_SIGNED_INTEGER = 1 << 2;
    private static final int FLAG_IS_PACKED = 1 << 3;
    /// Number of queued AudioQueue buffers rotating through hardware output.
    private static final int BUFFER_COUNT = 3;
    /// AudioToolbox framework lookup.
    private static final @Nullable SymbolLookup TOOLBOX =
            loadOptional("/System/Library/Frameworks/AudioToolbox.framework/AudioToolbox");
    /// Cached symbols.
    private static final MemorySegment AQ_NEW_OUTPUT = find(TOOLBOX, "AudioQueueNewOutput");
    private static final MemorySegment AQ_ALLOC_BUFFER = find(TOOLBOX, "AudioQueueAllocateBuffer");
    private static final MemorySegment AQ_ENQUEUE_BUFFER = find(TOOLBOX, "AudioQueueEnqueueBuffer");
    private static final MemorySegment AQ_START = find(TOOLBOX, "AudioQueueStart");
    private static final MemorySegment AQ_STOP = find(TOOLBOX, "AudioQueueStop");
    private static final MemorySegment AQ_DISPOSE = find(TOOLBOX, "AudioQueueDispose");
    /// Upcall function descriptor matching `AudioQueueOutputCallback(void*, AudioQueueRef, AudioQueueBufferRef)`.
    private static final FunctionDescriptor CALLBACK_DESC = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS);

    /// Utility class.
    private CoreAudioBackend() {}

    /// Returns `true` when macOS `AudioToolbox` exposes `AudioQueue` output symbols.
    public static boolean isAvailable() {
        return !AQ_NEW_OUTPUT.equals(NULL)
                && !AQ_ALLOC_BUFFER.equals(NULL)
                && !AQ_ENQUEUE_BUFFER.equals(NULL)
                && !AQ_START.equals(NULL)
                && !AQ_STOP.equals(NULL)
                && !AQ_DISPOSE.equals(NULL);
    }

    /// Returns the system default CoreAudio output descriptor.
    public static @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        if (!isAvailable()) {
            return List.of();
        }
        return List.of(new AudioDeviceInfo(
                "default",
                "CoreAudio Default Output",
                true,
                AudioFormat.STEREO_48K_FLOAT,
                64,
                4096,
                false
        ));
    }

    /// Opens a 3-buffer `AudioQueue` session fed lock-free from a [LockFreeAudioRingBuffer].
    public static AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        if (!isAvailable()) {
            throw new IOException("macOS AudioToolbox AudioQueue is unavailable");
        }
        AudioFormat format = config.preferredFormat();
        int bufferFrames = config.resolvedBufferFrames(format.sampleRate());
        int ringFrames = Math.max(4096, bufferFrames * 8);
        LockFreeAudioRingBuffer ringBuffer = LockFreeAudioRingBuffer.ofAtLeast(
                ringFrames, format.channels(), format.sampleFormat());
        Arena arena = Arena.ofShared();
        MemorySegment aq = NULL;
        boolean success = false;
        try {
            int bufferBytes = Math.toIntExact(format.bytesForFrames(bufferFrames));
            long latencyNanos = Math.round((double) bufferFrames * BUFFER_COUNT * 1_000_000_000.0 / format.sampleRate());
            CoreAudioSession session = new CoreAudioSession(
                    arena, ringBuffer, format, bufferFrames, bufferBytes, latencyNanos, callback);

            MethodHandle target = MethodHandles.lookup()
                    .findVirtual(CoreAudioSession.class, "onAudioQueueBuffer",
                            MethodType.methodType(void.class, MemorySegment.class, MemorySegment.class, MemorySegment.class))
                    .bindTo(session);
            MemorySegment upcallStub = Linker.nativeLinker().upcallStub(target, CALLBACK_DESC, arena);

            MemorySegment asbd = buildASBD(format, arena);
            MemorySegment aqOut = arena.allocate(ADDRESS);
            int status = callIPPPPPIP(AQ_NEW_OUTPUT, asbd, upcallStub, NULL, NULL, NULL, 0, aqOut);
            if (status != 0) {
                throw new IOException("AudioQueueNewOutput failed with OSStatus " + status);
            }
            aq = aqOut.get(ADDRESS, 0);
            session.audioQueue = aq;

            MemorySegment bufOut = arena.allocate(ADDRESS);
            for (int i = 0; i < BUFFER_COUNT; i++) {
                int allocStatus = callIPIP(AQ_ALLOC_BUFFER, aq, bufferBytes, bufOut);
                if (allocStatus != 0) {
                    throw new IOException("AudioQueueAllocateBuffer failed with OSStatus " + allocStatus);
                }
                MemorySegment bufferPtr = bufOut.get(ADDRESS, 0);
                session.buffers[i] = bufferPtr;
                fillAndEnqueue(bufferPtr, bufferBytes, ringBuffer, bufferFrames, aq, null);
            }
            success = true;
            return session;
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Failed to bind CoreAudio upcall handler", ex);
        } finally {
            if (!success) {
                if (!aq.equals(NULL)) {
                    callIPC(AQ_STOP, aq, (byte) 1);
                    callIPC(AQ_DISPOSE, aq, (byte) 1);
                }
                ringBuffer.close();
                arena.close();
            }
        }
    }

    /// Builds a 40-byte CoreAudio `AudioStreamBasicDescription`.
    private static MemorySegment buildASBD(AudioFormat format, Arena arena) {
        MemorySegment seg = arena.allocate(40, 8);
        int flags = FLAG_IS_PACKED | (format.sampleFormat().isFloatingPoint() ? FLAG_IS_FLOAT : FLAG_IS_SIGNED_INTEGER);
        int bytesPerFrame = format.bytesPerFrame();
        int bitsPerChannel = format.sampleFormat().bytesPerSample() * 8;
        seg.set(JAVA_DOUBLE, 0, format.sampleRate());
        seg.set(JAVA_INT, 8, K_AUDIO_FORMAT_LINEAR_PCM);
        seg.set(JAVA_INT, 12, flags);
        seg.set(JAVA_INT, 16, bytesPerFrame);
        seg.set(JAVA_INT, 20, 1);
        seg.set(JAVA_INT, 24, bytesPerFrame);
        seg.set(JAVA_INT, 28, format.channels());
        seg.set(JAVA_INT, 32, bitsPerChannel);
        seg.set(JAVA_INT, 36, 0);
        return seg;
    }

    /// Copies PCM frames from `ringBuffer` into an `AudioQueueBuffer` (zero-filling underruns) and re-enqueues it.
    private static void fillAndEnqueue(
            MemorySegment bufferPtr,
            int bufferBytes,
            LockFreeAudioRingBuffer ringBuffer,
            int bufferFrames,
            MemorySegment aq,
            @Nullable AtomicLong xrunCount
    ) {
        MemorySegment aqBuffer = bufferPtr.reinterpret(32);
        MemorySegment audioData = aqBuffer.get(ADDRESS, 8).reinterpret(bufferBytes);
        int readFrames = ringBuffer.readSegment(audioData, bufferFrames);
        if (readFrames < bufferFrames) {
            long readBytes = (long) readFrames * ringBuffer.bytesPerFrame();
            audioData.asSlice(readBytes, bufferBytes - readBytes).fill((byte) 0);
            if (xrunCount != null) {
                xrunCount.incrementAndGet();
            }
        }
        aqBuffer.set(JAVA_INT, 16, bufferBytes);
        callIPPIP(AQ_ENQUEUE_BUFFER, aq, bufferPtr, 0, NULL);
    }

    /// Loads an optional macOS framework without throwing on other OSes.
    private static @Nullable SymbolLookup loadOptional(String path) {
        try {
            return tryLoad(path, Arena.global());
        } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) {
            return null;
        }
    }

    /// Finds an optional symbol or returns [MemorySegment#NULL].
    private static MemorySegment find(@Nullable SymbolLookup lookup, String name) {
        return lookup == null ? NULL : lookup.find(name).orElse(NULL);
    }

    /// Three-buffer `AudioQueue` session fed lock-free from [AudioEngine]'s dedicated platform thread.
    @NotNullByDefault
    private static final class CoreAudioSession extends org.glavo.oruto.audio.system.internal.PushAudioSession {
        /// Shared arena owning the upcall stub.
        private final Arena arena;
        /// Off-heap SPSC ring bridging Java mixer thread to CoreAudio callback thread.
        private final LockFreeAudioRingBuffer ringBuffer;
        /// Allocated `AudioQueueBufferRef` array.
        private final MemorySegment[] buffers = new MemorySegment[BUFFER_COUNT];
        /// Size of one buffer in bytes.
        private final int bufferBytes;
        /// Underrun counter passed to native callback helper.
        private final AtomicLong callbackXruns = new AtomicLong();
        /// Native `AudioQueueRef` pointer.
        MemorySegment audioQueue = NULL;

        /// Initializes the CoreAudio session state.
        CoreAudioSession(
                Arena arena,
                LockFreeAudioRingBuffer ringBuffer,
                AudioFormat format,
                int bufferFrames,
                int bufferBytes,
                long latencyNanos,
                AudioRenderCallback callback
        ) {
            super(format, callback, bufferFrames, AudioShareMode.SHARED, latencyNanos, true);
            this.arena = arena;
            this.ringBuffer = ringBuffer;
            this.bufferBytes = bufferBytes;
        }

        /// Zero-allocation native `AudioQueueOutputCallback` guarded by an outer `Throwable` barrier.
        @SuppressWarnings("unused")
        void onAudioQueueBuffer(MemorySegment userData, MemorySegment inAQ, MemorySegment inBuffer) {
            try {
                if (!isRunning()) {
                    return;
                }
                long before = callbackXruns.get();
                fillAndEnqueue(inBuffer, bufferBytes, ringBuffer, blockFrames(), inAQ, callbackXruns);
                if (callbackXruns.get() > before) {
                    incrementXrun();
                }
            } catch (Throwable ignored) {
                // Never allow Java exceptions to unwind across the CoreAudio native frame.
            }
        }

        @Override
        public void start() {
            if (markRunning()) {
                callIPP(AQ_START, audioQueue, NULL);
            }
        }

        @Override
        public void stop() {
            if (markStoppedIfRunning()) {
                callIPC(AQ_STOP, audioQueue, (byte) 1);
            }
        }

        @Override
        public void pump() {
            if (!isRunning()) {
                return;
            }
            if (ringBuffer.availableWriteFrames() < blockFrames()) {
                LockSupport.parkNanos(1_000_000L);
                return;
            }
            int rendered = renderFrames(blockSegment(), blockFrames());
            if (rendered <= 0) {
                blockSegment().fill((byte) 0);
                ringBuffer.writeSegment(blockSegment(), blockFrames());
            } else {
                ringBuffer.writeSegment(blockSegment(), rendered);
            }
        }

        @Override
        public void close() {
            if (!markClosed()) {
                return;
            }
            if (!audioQueue.equals(NULL)) {
                // Stop and dispose synchronously before releasing the ring buffer or upcall arena.
                callIPC(AQ_STOP, audioQueue, (byte) 1);
                callIPC(AQ_DISPOSE, audioQueue, (byte) 1);
                audioQueue = NULL;
            }
            ringBuffer.close();
            releaseBlockBuffer();
            arena.close();
        }
    }
}
