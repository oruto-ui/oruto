package org.glavo.oruto.audio;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-allocation multi-voice and stream PCM mixer implementing [AudioRenderCallback].
///
/// Uses pre-allocated voice slots, pre-allocated stream slots, a bounded lock-free MPSC command
/// ring, and a fixed 64-bucket log2 latency histogram.
@NotNullByDefault
final class AudioMixer implements AudioRenderCallback {
    /// Fixed capacity of the lock-free MPSC command ring (power of two).
    private static final int COMMAND_CAPACITY = 512;
    /// Bitmask for indexing [#commands].
    private static final int COMMAND_MASK = COMMAND_CAPACITY - 1;
    /// Maximum concurrent [AudioOutputStream] instances attached to one engine.
    static final int MAX_STREAMS = 16;
    /// Linear region limit below which the soft clipper is bit-exact identity.
    private static final float SOFT_CLIP_KNEE = 0.8f;
    /// Headroom width above [#SOFT_CLIP_KNEE] compressed smoothly toward `1.0`.
    private static final float SOFT_CLIP_HEADROOM = 1.0f - SOFT_CLIP_KNEE;
    /// Command opcodes.
    private static final int CMD_PLAY = 1;
    private static final int CMD_STOP = 2;
    private static final int CMD_SET_VOLUME = 3;
    private static final int CMD_SET_PAN = 4;
    private static final int CMD_FADE_OUT = 5;
    private static final int CMD_STOP_ALL = 6;
    /// Stream slot states for lock-free UAF-safe close handoff.
    static final int STREAM_FREE = 0;
    static final int STREAM_ACTIVE = 1;
    static final int STREAM_IN_RENDER = 2;
    static final int STREAM_CLOSING = 3;

    /// VarHandle for per-command publication sequence.
    private static final VarHandle CMD_READY_SEQ;
    /// VarHandle for per-voice producer reservation generation.
    private static final VarHandle VOICE_CLAIMED_GEN;
    /// VarHandle for per-stream slot lifecycle state.
    private static final VarHandle STREAM_STATE;

    static {
        try {
            var lookup = MethodHandles.lookup();
            CMD_READY_SEQ = lookup.findVarHandle(CommandSlot.class, "readySeq", long.class);
            VOICE_CLAIMED_GEN = lookup.findVarHandle(VoiceSlot.class, "claimedGeneration", long.class);
            STREAM_STATE = lookup.findVarHandle(StreamSlot.class, "state", int.class);
        } catch (ReflectiveOperationException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    /// Pre-allocated MPSC command slot.
    @NotNullByDefault
    private static final class CommandSlot {
        /// Monotonic ready sequence (`slotSeq + 1`) published with release ordering.
        @SuppressWarnings("FieldMayBeFinal")
        long readySeq;
        /// Command opcode.
        int opcode;
        /// Target voice slot index.
        int slotIndex;
        /// Expected voice generation id.
        long generation;
        /// Clip reference for [AudioMixer#CMD_PLAY].
        @Nullable AudioClip clip;
        /// Primary scalar parameter (volume, pan, or fade frames).
        float value;
        /// Secondary scalar parameter (pan for [AudioMixer#CMD_PLAY]).
        float pan;
        /// Loop flag for [AudioMixer#CMD_PLAY].
        boolean loop;
    }

    /// Pre-allocated playback voice slot.
    @NotNullByDefault
    private static final class VoiceSlot {
        /// Non-zero while reserved by a producer or active on the audio thread.
        @SuppressWarnings("FieldMayBeFinal")
        long claimedGeneration;
        /// Active generation visible only on the audio thread.
        long activeGeneration;
        /// Currently playing clip reference.
        @Nullable AudioClip clip;
        /// Fractional source frame cursor.
        double framePosition;
        /// Voice gain multiplier in `[0, 4]`.
        float volume = 1f;
        /// Stereo pan position in `[-1, 1]`.
        float pan;
        /// Precomputed equal-power left gain.
        float leftGain = 1f;
        /// Precomputed equal-power right gain.
        float rightGain = 1f;
        /// Whether playback loops back to frame `0`.
        boolean loop;
        /// Whether playback is actively mixing on the audio thread.
        boolean active;
        /// Remaining fade-out frames (`0` means no fade active).
        int fadeRemainingFrames;
        /// Total fade-out duration in frames.
        int fadeTotalFrames;
    }

    /// Pre-allocated streaming source slot.
    @NotNullByDefault
    static final class StreamSlot {
        /// Lock-free state machine (`STREAM_FREE`, `STREAM_ACTIVE`, `STREAM_IN_RENDER`, `STREAM_CLOSING`).
        @SuppressWarnings("FieldMayBeFinal")
        int state;
        /// Attached ring buffer owned until closed by producer or audio thread.
        @Nullable LockFreeAudioRingBuffer ringBuffer;
        /// Source sample rate in hertz.
        int sourceSampleRate;
        /// Source channel count.
        int sourceChannels;
        /// Fractional frame cursor carried across resampled blocks.
        double fractionalPosition;
        /// Dynamic stream volume multiplier.
        volatile float volume = 1f;
        /// Optional pending flush flag? Handled on ring buffer directly.
        volatile boolean active;
    }

    /// Pre-allocated voice table.
    private final VoiceSlot[] voices;
    /// Pre-allocated streaming source table.
    private final StreamSlot[] streams;
    /// Pre-allocated lock-free MPSC command ring.
    private final CommandSlot[] commands;
    /// Producer sequence counter for claiming command slots.
    private final AtomicLong cmdWriteSeq = new AtomicLong();
    /// Consumer cursor for draining command slots.
    private long cmdReadSeq;
    /// Monotonic voice generation id source (starts at `1` so `0` means unclaimed).
    private final AtomicLong nextGeneration = new AtomicLong(1L);
    /// Pre-allocated interleaved float mixing buffer.
    private float[] mixBuffer;
    /// Fixed 64-bucket log2 histogram of render callback durations in nanoseconds.
    private final long[] durationHistogram = new long[64];
    /// Total callbacks counted since warmup reset.
    private final AtomicLong callbackCount = new AtomicLong();
    /// Maximum single render duration in nanoseconds.
    private final AtomicLong callbackMaxNanos = new AtomicLong();
    /// Snapshot of currently active voices updated on the audio thread.
    private final AtomicInteger activeVoiceCount = new AtomicInteger();
    /// Master volume multiplier.
    private volatile float masterVolume = 1f;
    /// Master mute toggle.
    private volatile boolean muted;
    /// Consecutive silent output frames accumulated since last audible signal.
    private long silentFrames;
    /// Signals the audio thread to reset silent frame tracking after UI activity.
    private final AtomicBoolean resetSilence = new AtomicBoolean();
    /// Last output sample rate used to convert fade-out durations to frames.
    private volatile int nominalSampleRate;
    /// Flag guarding telemetry histogram reads during rare `telemetry()` calls.
    private volatile long p99SnapshotNanos;
    /// Whether this mixer is running during silent JIT warmup.
    private boolean warmingUp;

    /// Creates a mixer with `maxVoices` pre-allocated voices and an initial scratch buffer.
    AudioMixer(int maxVoices, AudioFormat initialFormat, int initialBufferFrames) {
        this.voices = new VoiceSlot[maxVoices];
        for (int i = 0; i < maxVoices; i++) {
            this.voices[i] = new VoiceSlot();
        }
        this.streams = new StreamSlot[MAX_STREAMS];
        for (int i = 0; i < MAX_STREAMS; i++) {
            this.streams[i] = new StreamSlot();
        }
        this.commands = new CommandSlot[COMMAND_CAPACITY];
        for (int i = 0; i < COMMAND_CAPACITY; i++) {
            this.commands[i] = new CommandSlot();
        }
        this.nominalSampleRate = initialFormat.sampleRate();
        int initialSamples = Math.max(4096, initialBufferFrames * initialFormat.channels());
        this.mixBuffer = new float[initialSamples];
    }

    /// Runs `blocks` silent render iterations so HotSpot JIT compiles mix, resample, clip, and conversion loops.
    void warmup(AudioFormat format, int bufferFrames, int blocks) {
        warmingUp = true;
        try (Arena tempArena = Arena.ofConfined()) {
            MemorySegment scratch = tempArena.allocate(format.bytesForFrames(bufferFrames), 8);
            for (int i = 0; i < blocks; i++) {
                render(scratch, bufferFrames, format);
            }
        } finally {
            warmingUp = false;
            Arrays.fill(durationHistogram, 0L);
            callbackCount.set(0L);
            callbackMaxNanos.set(0L);
            p99SnapshotNanos = 0L;
            silentFrames = 0L;
            activeVoiceCount.set(0);
        }
    }

    /// Reserves a voice slot and enqueues playback without blocking or allocating.
    AudioPlaybackHandle play(AudioClip clip, float volume, float pan, boolean loop) {
        long gen = nextGeneration.getAndIncrement();
        int slotIndex = claimVoiceSlot(gen);
        if (slotIndex < 0) {
            return AudioPlaybackHandle.inactive(this);
        }
        float clampedVol = clampVolume(volume);
        float clampedPan = clampPan(pan);
        if (!enqueueCommand(CMD_PLAY, slotIndex, gen, clip, clampedVol, clampedPan, loop)) {
            VOICE_CLAIMED_GEN.compareAndSet(voices[slotIndex], gen, 0L);
            return AudioPlaybackHandle.inactive(this);
        }
        resetSilence.set(true);
        return new AudioPlaybackHandle(this, slotIndex, gen);
    }

    /// Claims a free voice slot with a single lock-free CAS scan.
    private int claimVoiceSlot(long generation) {
        for (int i = 0; i < voices.length; i++) {
            VoiceSlot slot = voices[i];
            if ((long) VOICE_CLAIMED_GEN.getOpaque(slot) == 0L
                    && VOICE_CLAIMED_GEN.compareAndSet(slot, 0L, generation)) {
                return i;
            }
        }
        return -1;
    }

    /// Returns whether the voice referenced by `(slotIndex, generation)` is still claimed and playing.
    boolean isPlaying(int slotIndex, long generation) {
        if (slotIndex < 0 || slotIndex >= voices.length || generation == 0L) {
            return false;
        }
        return (long) VOICE_CLAIMED_GEN.getAcquire(voices[slotIndex]) == generation;
    }

    /// Enqueues a stop command for one voice generation.
    void stopVoice(int slotIndex, long generation) {
        if (slotIndex >= 0 && slotIndex < voices.length && generation != 0L) {
            enqueueCommand(CMD_STOP, slotIndex, generation, null, 0f, 0f, false);
        }
    }

    /// Enqueues a dynamic volume update for one voice generation.
    void setVoiceVolume(int slotIndex, long generation, float volume) {
        if (slotIndex >= 0 && slotIndex < voices.length && generation != 0L) {
            enqueueCommand(CMD_SET_VOLUME, slotIndex, generation, null, clampVolume(volume), 0f, false);
        }
    }

    /// Enqueues a dynamic stereo pan update for one voice generation.
    void setVoicePan(int slotIndex, long generation, float pan) {
        if (slotIndex >= 0 && slotIndex < voices.length && generation != 0L) {
            enqueueCommand(CMD_SET_PAN, slotIndex, generation, null, clampPan(pan), 0f, false);
        }
    }

    /// Enqueues a linear fade-out to silence for one voice generation.
    void fadeOutVoice(int slotIndex, long generation, Duration duration) {
        if (slotIndex < 0 || slotIndex >= voices.length || generation == 0L) {
            return;
        }
        if (duration.isZero() || duration.isNegative()) {
            stopVoice(slotIndex, generation);
            return;
        }
        double seconds = duration.toNanos() / 1_000_000_000.0;
        int frames = Math.max(1, (int) Math.round(seconds * nominalSampleRate));
        enqueueCommand(CMD_FADE_OUT, slotIndex, generation, null, frames, 0f, false);
    }

    /// Enqueues stopping all active clip voices.
    void stopAll() {
        enqueueCommand(CMD_STOP_ALL, -1, 0L, null, 0f, 0f, false);
    }

    /// Attaches a new streaming ring buffer slot lock-free, returning its index or `-1` if full.
    int attachStream(LockFreeAudioRingBuffer ringBuffer, int sampleRate, int channels) {
        for (int i = 0; i < streams.length; i++) {
            StreamSlot slot = streams[i];
            if (STREAM_STATE.compareAndSet(slot, STREAM_FREE, STREAM_CLOSING)) {
                slot.ringBuffer = ringBuffer;
                slot.sourceSampleRate = sampleRate;
                slot.sourceChannels = channels;
                slot.fractionalPosition = 0.0;
                slot.volume = 1f;
                slot.active = true;
                STREAM_STATE.setRelease(slot, STREAM_ACTIVE);
                return i;
            }
        }
        return -1;
    }

    /// Updates dynamic volume for an attached stream slot.
    void setStreamVolume(int slotIndex, float volume) {
        if (slotIndex >= 0 && slotIndex < streams.length) {
            streams[slotIndex].volume = clampVolume(volume);
        }
    }

    /// Marks stream activity so the engine exits idle-suspend tracking.
    void markActivity() {
        resetSilence.set(true);
    }

    /// Detaches a stream slot without blocking or risking use-after-free of its off-heap arena.
    void detachStream(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= streams.length) {
            return;
        }
        StreamSlot slot = streams[slotIndex];
        slot.active = false;
        while (true) {
            int state = (int) STREAM_STATE.getAcquire(slot);
            if (state == STREAM_FREE) {
                return;
            }
            if (state == STREAM_ACTIVE && STREAM_STATE.compareAndSet(slot, STREAM_ACTIVE, STREAM_CLOSING)) {
                @Nullable LockFreeAudioRingBuffer rb = slot.ringBuffer;
                slot.ringBuffer = null;
                slot.fractionalPosition = 0.0;
                if (rb != null) {
                    rb.close();
                }
                STREAM_STATE.setRelease(slot, STREAM_FREE);
                return;
            }
            if (state == STREAM_IN_RENDER && STREAM_STATE.compareAndSet(slot, STREAM_IN_RENDER, STREAM_CLOSING)) {
                // Audio thread will close the ring buffer and transition STREAM_CLOSING -> STREAM_FREE immediately.
                return;
            }
            if (state == STREAM_CLOSING) {
                return;
            }
        }
    }

    /// Sets master gain multiplier clamped to `[0, 4]`.
    void setMasterVolume(float volume) {
        this.masterVolume = clampVolume(volume);
    }

    /// Sets master mute state.
    void setMuted(boolean muted) {
        this.muted = muted;
    }

    /// Returns the number of consecutive silent output frames rendered since the last audio activity.
    long silentFrames() {
        return silentFrames;
    }

    /// Returns the latest active voice count snapshot.
    int activeVoices() {
        return activeVoiceCount.get();
    }

    /// Returns the cumulative render callback count.
    long callbackCount() {
        return callbackCount.get();
    }

    /// Returns the longest single render callback execution time in nanoseconds.
    long callbackMaxNanos() {
        return callbackMaxNanos.get();
    }

    /// Returns the approximate 99th-percentile render callback time in nanoseconds.
    long callbackP99Nanos() {
        return p99SnapshotNanos;
    }

    /// Pushes a command into the bounded lock-free MPSC ring without blocking or allocating.
    private boolean enqueueCommand(
            int opcode,
            int slotIndex,
            long generation,
            @Nullable AudioClip clip,
            float value,
            float pan,
            boolean loop
    ) {
        long read = cmdReadSeq;
        long seq;
        while (true) {
            seq = cmdWriteSeq.get();
            if (seq - read >= COMMAND_CAPACITY) {
                return false;
            }
            if (cmdWriteSeq.compareAndSet(seq, seq + 1L)) {
                break;
            }
        }
        CommandSlot slot = commands[(int) (seq & COMMAND_MASK)];
        slot.opcode = opcode;
        slot.slotIndex = slotIndex;
        slot.generation = generation;
        slot.clip = clip;
        slot.value = value;
        slot.pan = pan;
        slot.loop = loop;
        CMD_READY_SEQ.setRelease(slot, seq + 1L);
        return true;
    }

    /// Drains all published commands on the audio thread.
    private void drainCommands() {
        while (true) {
            long seq = cmdReadSeq;
            CommandSlot slot = commands[(int) (seq & COMMAND_MASK)];
            long ready = (long) CMD_READY_SEQ.getAcquire(slot);
            if (ready != seq + 1L) {
                return;
            }
            int opcode = slot.opcode;
            int idx = slot.slotIndex;
            long gen = slot.generation;
            @Nullable AudioClip clip = slot.clip;
            float value = slot.value;
            float pan = slot.pan;
            boolean loop = slot.loop;
            slot.clip = null;
            CMD_READY_SEQ.setRelease(slot, 0L);
            cmdReadSeq = seq + 1L;

            switch (opcode) {
                case CMD_PLAY -> {
                    if (clip != null && idx >= 0 && idx < voices.length) {
                        VoiceSlot v = voices[idx];
                        v.activeGeneration = gen;
                        v.clip = clip;
                        v.framePosition = 0.0;
                        v.volume = value;
                        v.pan = pan;
                        updateStereoGains(v);
                        v.loop = loop;
                        v.fadeRemainingFrames = 0;
                        v.fadeTotalFrames = 0;
                        v.active = true;
                    }
                }
                case CMD_STOP -> {
                    if (idx >= 0 && idx < voices.length) {
                        VoiceSlot v = voices[idx];
                        if (v.active && v.activeGeneration == gen) {
                            releaseVoice(v);
                        }
                    }
                }
                case CMD_SET_VOLUME -> {
                    if (idx >= 0 && idx < voices.length) {
                        VoiceSlot v = voices[idx];
                        if (v.active && v.activeGeneration == gen) {
                            v.volume = value;
                            updateStereoGains(v);
                        }
                    }
                }
                case CMD_SET_PAN -> {
                    if (idx >= 0 && idx < voices.length) {
                        VoiceSlot v = voices[idx];
                        if (v.active && v.activeGeneration == gen) {
                            v.pan = value;
                            updateStereoGains(v);
                        }
                    }
                }
                case CMD_FADE_OUT -> {
                    if (idx >= 0 && idx < voices.length) {
                        VoiceSlot v = voices[idx];
                        if (v.active && v.activeGeneration == gen) {
                            int frames = Math.max(1, (int) value);
                            v.fadeTotalFrames = frames;
                            v.fadeRemainingFrames = frames;
                        }
                    }
                }
                case CMD_STOP_ALL -> {
                    for (int i = 0; i < voices.length; i++) {
                        VoiceSlot v = voices[i];
                        if (v.active) {
                            releaseVoice(v);
                        }
                    }
                }
                default -> {}
            }
        }
    }

    /// Releases a voice slot back to producer reservation pool.
    private static void releaseVoice(VoiceSlot voice) {
        long gen = voice.activeGeneration;
        voice.active = false;
        voice.clip = null;
        voice.activeGeneration = 0L;
        voice.fadeRemainingFrames = 0;
        voice.fadeTotalFrames = 0;
        VOICE_CLAIMED_GEN.compareAndSet(voice, gen, 0L);
    }

    /// Renders `frameCount` mixed interleaved PCM frames into `outputBuffer` with zero steady-state allocations.
    @Override
    public int render(MemorySegment outputBuffer, int frameCount, AudioFormat format) {
        if (frameCount <= 0) {
            return 0;
        }
        long startNanos = warmingUp ? 0L : System.nanoTime();
        int outRate = format.sampleRate();
        int outChannels = format.channels();
        nominalSampleRate = outRate;

        int requiredSamples = frameCount * outChannels;
        if (mixBuffer.length < requiredSamples) {
            // Only reached on unexpected format/buffer growth outside steady state.
            mixBuffer = new float[requiredSamples];
        }
        Arrays.fill(mixBuffer, 0, requiredSamples, 0f);

        drainCommands();
        if (resetSilence.getAndSet(false)) {
            silentFrames = 0L;
        }

        boolean hadSignal = false;
        int playingCount = 0;
        for (int i = 0; i < voices.length; i++) {
            VoiceSlot voice = voices[i];
            if (voice.active) {
                if (mixVoice(voice, frameCount, outRate, outChannels)) {
                    hadSignal = true;
                }
                if (voice.active) {
                    playingCount++;
                }
            }
        }

        for (int i = 0; i < streams.length; i++) {
            StreamSlot slot = streams[i];
            if (slot.active && mixStream(slot, frameCount, outRate, outChannels)) {
                hadSignal = true;
            }
        }

        float gain = muted ? 0f : masterVolume;
        writeOutput(outputBuffer, frameCount, outChannels, format.sampleFormat(), gain);

        if (!warmingUp) {
            activeVoiceCount.setRelease(playingCount);
            if (hadSignal || playingCount > 0) {
                silentFrames = 0L;
            } else {
                silentFrames += frameCount;
            }
            long elapsed = System.nanoTime() - startNanos;
            recordDuration(elapsed);
        }
        return frameCount;
    }

    /// Mixes one active [AudioClip] voice into [#mixBuffer] with linear resampling and equal-power pan.
    private boolean mixVoice(VoiceSlot voice, int frameCount, int outRate, int outChannels) {
        @Nullable AudioClip clip = voice.clip;
        if (clip == null || clip.frameCount() == 0) {
            releaseVoice(voice);
            return false;
        }
        float[] src = clip.samplesUnsafe();
        int srcFrames = clip.frameCount();
        int srcChannels = clip.channels();
        double step = (double) clip.sampleRate() / outRate;
        double pos = voice.framePosition;
        boolean loop = voice.loop;
        float leftGain = voice.leftGain;
        float rightGain = voice.rightGain;
        int fadeRem = voice.fadeRemainingFrames;
        int fadeTot = voice.fadeTotalFrames;
        boolean produced = false;

        for (int f = 0; f < frameCount; f++) {
            if (pos >= srcFrames) {
                if (loop) {
                    pos %= srcFrames;
                } else {
                    releaseVoice(voice);
                    return produced;
                }
            }
            float fade = 1f;
            if (fadeTot > 0) {
                if (fadeRem <= 0) {
                    releaseVoice(voice);
                    return produced;
                }
                fade = (float) fadeRem / fadeTot;
                fadeRem--;
            }

            int idx0 = (int) pos;
            int idx1 = idx0 + 1;
            if (idx1 >= srcFrames) {
                idx1 = loop ? 0 : idx0;
            }
            float frac = (float) (pos - idx0);
            int base0 = idx0 * srcChannels;
            int base1 = idx1 * srcChannels;
            int outBase = f * outChannels;

            if (srcChannels == 1) {
                float s0 = src[base0];
                float s1 = src[base1];
                float sample = (s0 + (s1 - s0) * frac) * fade;
                if (outChannels == 2) {
                    mixBuffer[outBase] += sample * leftGain;
                    mixBuffer[outBase + 1] += sample * rightGain;
                } else {
                    float monoGain = voice.volume;
                    for (int ch = 0; ch < outChannels; ch++) {
                        mixBuffer[outBase + ch] += sample * monoGain;
                    }
                }
            } else if (srcChannels == 2 && outChannels == 2) {
                float l = (src[base0] + (src[base1] - src[base0]) * frac) * fade;
                float r = (src[base0 + 1] + (src[base1 + 1] - src[base0 + 1]) * frac) * fade;
                mixBuffer[outBase] += l * leftGain;
                mixBuffer[outBase + 1] += r * rightGain;
            } else {
                float g = voice.volume * fade;
                for (int ch = 0; ch < outChannels; ch++) {
                    int srcCh = ch < srcChannels ? ch : (ch % srcChannels);
                    float s0 = src[base0 + srcCh];
                    float s1 = src[base1 + srcCh];
                    mixBuffer[outBase + ch] += (s0 + (s1 - s0) * frac) * g;
                }
            }
            produced = true;
            pos += step;
        }

        voice.framePosition = pos;
        voice.fadeRemainingFrames = fadeRem;
        if (fadeTot > 0 && fadeRem <= 0) {
            releaseVoice(voice);
        }
        return produced;
    }

    /// Mixes one active [AudioOutputStream] ring buffer slot with lock-free UAF-safe close handoff.
    private boolean mixStream(StreamSlot slot, int frameCount, int outRate, int outChannels) {
        if (!STREAM_STATE.compareAndSet(slot, STREAM_ACTIVE, STREAM_IN_RENDER)) {
            return false;
        }
        boolean produced = false;
        try {
            @Nullable LockFreeAudioRingBuffer rb = slot.ringBuffer;
            if (rb == null) {
                return false;
            }
            if (rb.applyPendingClear()) {
                slot.fractionalPosition = 0.0;
                return false;
            }
            long read = rb.readCursorOpaque();
            long write = rb.writeCursorAcquire();
            long available = write - read;
            if (available <= 0L) {
                return false;
            }

            int srcRate = slot.sourceSampleRate;
            int srcChannels = slot.sourceChannels;
            float vol = slot.volume;
            double step = (double) srcRate / outRate;
            double fracPos = slot.fractionalPosition;
            long consumedFrames = 0L;

            for (int f = 0; f < frameCount; f++) {
                long idx0Offset = (long) fracPos;
                if (idx0Offset >= available) {
                    break;
                }
                long abs0 = read + idx0Offset;
                long abs1 = (idx0Offset + 1L < available) ? abs0 + 1L : abs0;
                float frac = (float) (fracPos - idx0Offset);
                int outBase = f * outChannels;
                for (int ch = 0; ch < outChannels; ch++) {
                    int srcCh = ch < srcChannels ? ch : (ch % srcChannels);
                    float s0 = rb.peekNormalizedSample(abs0, srcCh);
                    float s1 = rb.peekNormalizedSample(abs1, srcCh);
                    mixBuffer[outBase + ch] += (s0 + (s1 - s0) * frac) * vol;
                }
                produced = true;
                fracPos += step;
                consumedFrames = (long) fracPos;
            }

            if (consumedFrames > 0L) {
                long clampedAdvance = Math.min(available, consumedFrames);
                rb.advanceReadCursor(read + clampedAdvance);
                slot.fractionalPosition = fracPos - clampedAdvance;
            } else {
                slot.fractionalPosition = fracPos;
            }
        } finally {
            if (!STREAM_STATE.compareAndSet(slot, STREAM_IN_RENDER, STREAM_ACTIVE)) {
                // Producer requested close while this slot was rendering; finalize cleanup safely here.
                @Nullable LockFreeAudioRingBuffer rb = slot.ringBuffer;
                slot.ringBuffer = null;
                slot.fractionalPosition = 0.0;
                if (rb != null) {
                    rb.close();
                }
                STREAM_STATE.setRelease(slot, STREAM_FREE);
            }
        }
        return produced;
    }

    /// Applies master gain, smooth soft clipping, and format conversion into `outputBuffer`.
    private void writeOutput(
            MemorySegment outputBuffer,
            int frameCount,
            int channels,
            AudioSampleFormat sampleFormat,
            float masterGain
    ) {
        int totalSamples = frameCount * channels;
        long byteOffset = 0L;
        switch (sampleFormat) {
            case FLOAT32 -> {
                for (int i = 0; i < totalSamples; i++) {
                    float sample = softClip(mixBuffer[i] * masterGain);
                    outputBuffer.set(ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset, sample);
                    byteOffset += 4L;
                }
            }
            case INT16 -> {
                for (int i = 0; i < totalSamples; i++) {
                    float sample = softClip(mixBuffer[i] * masterGain);
                    short quantized = (short) Math.round(sample * 32_767f);
                    outputBuffer.set(ValueLayout.JAVA_SHORT_UNALIGNED, byteOffset, quantized);
                    byteOffset += 2L;
                }
            }
            case INT24_PACKED -> {
                for (int i = 0; i < totalSamples; i++) {
                    float sample = softClip(mixBuffer[i] * masterGain);
                    int quantized = Math.round(sample * 8_388_607f);
                    outputBuffer.set(ValueLayout.JAVA_BYTE, byteOffset, (byte) quantized);
                    outputBuffer.set(ValueLayout.JAVA_BYTE, byteOffset + 1L, (byte) (quantized >>> 8));
                    outputBuffer.set(ValueLayout.JAVA_BYTE, byteOffset + 2L, (byte) (quantized >>> 16));
                    byteOffset += 3L;
                }
            }
            case INT32 -> {
                for (int i = 0; i < totalSamples; i++) {
                    float sample = softClip(mixBuffer[i] * masterGain);
                    int quantized = (int) Math.round((double) sample * 2_147_483_647.0);
                    outputBuffer.set(ValueLayout.JAVA_INT_UNALIGNED, byteOffset, quantized);
                    byteOffset += 4L;
                }
            }
        }
    }

    /// Smooth soft clipper: exact identity inside `[-0.8, 0.8]` and C1 rational `tanh` knee approaching `±1.0`.
    static float softClip(float x) {
        if (!Float.isFinite(x)) {
            return 0f;
        }
        float abs = Math.abs(x);
        if (abs <= SOFT_CLIP_KNEE) {
            return x;
        }
        float u = (abs - SOFT_CLIP_KNEE) / SOFT_CLIP_HEADROOM;
        float tanh;
        if (u >= 3.0f) {
            tanh = 1.0f;
        } else {
            float u2 = u * u;
            tanh = u * (27.0f + u2) / (27.0f + 9.0f * u2);
        }
        float clipped = SOFT_CLIP_KNEE + SOFT_CLIP_HEADROOM * tanh;
        return x < 0f ? -clipped : clipped;
    }

    /// Updates equal-power left/right gain multipliers on `voice`.
    private static void updateStereoGains(VoiceSlot voice) {
        double angle = (voice.pan + 1.0) * (Math.PI * 0.25);
        voice.leftGain = (float) (voice.volume * Math.cos(angle) * Math.sqrt(2.0));
        voice.rightGain = (float) (voice.volume * Math.sin(angle) * Math.sqrt(2.0));
    }

    /// Records callback duration in the fixed 64-bucket log2 histogram with zero allocations.
    private void recordDuration(long elapsedNanos) {
        long clamped = Math.max(0L, elapsedNanos);
        long count = callbackCount.incrementAndGet();
        long prevMax = callbackMaxNanos.get();
        while (clamped > prevMax && !callbackMaxNanos.compareAndSet(prevMax, clamped)) {
            prevMax = callbackMaxNanos.get();
        }
        int bucket = clamped <= 0L ? 0 : Math.min(63, 63 - Long.numberOfLeadingZeros(clamped));
        durationHistogram[bucket]++;
        // Refresh p99 snapshot cheaply on the audio thread without extra locks.
        long target = (count * 99L + 99L) / 100L;
        long cumulative = 0L;
        long p99 = clamped;
        for (int b = 0; b < durationHistogram.length; b++) {
            cumulative += durationHistogram[b];
            if (cumulative >= target) {
                long upper = b >= 62 ? Long.MAX_VALUE : (1L << (b + 1));
                p99 = Math.min(callbackMaxNanos.get(), upper);
                break;
            }
        }
        p99SnapshotNanos = p99;
    }

    /// Clamps gain multipliers to `[0, 4]`.
    private static float clampVolume(float volume) {
        if (!Float.isFinite(volume) || volume < 0f) {
            return 0f;
        }
        return Math.min(4f, volume);
    }

    /// Clamps stereo pan to `[-1, 1]`.
    private static float clampPan(float pan) {
        if (!Float.isFinite(pan)) {
            return 0f;
        }
        return Math.max(-1f, Math.min(1f, pan));
    }
}
