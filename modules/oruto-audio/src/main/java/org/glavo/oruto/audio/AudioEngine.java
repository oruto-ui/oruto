package org.glavo.oruto.audio;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import org.glavo.oruto.audio.spi.AudioBackendProvider;
import org.glavo.oruto.audio.spi.AudioBackendRegistry;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.NullAudioBackendProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// High-level low-latency audio output engine owning a single `MAX_PRIORITY` daemon platform thread.
///
/// Supports multi-voice [AudioClip] mixing, direct [AudioOutputStream] push streams, live
/// [AudioTelemetry], and automatic hardware suspend on idle (Zero Idle Cost).
@NotNullByDefault
public final class AudioEngine implements AutoCloseable {
    /// Silent JIT warmup blocks rendered before starting live output.
    private static final int WARMUP_BLOCKS = 8;

    /// Active backend provider that opened [#session].
    private final AudioBackendProvider provider;
    /// Negotiated backend output session.
    private final AudioOutputSession session;
    /// Zero-allocation PCM mixer feeding [#session].
    private final AudioMixer mixer;
    /// Silence threshold in output frames before auto-suspending (`Long.MAX_VALUE` when disabled).
    private final long suspendThresholdFrames;
    /// Dedicated high-priority platform thread (never a virtual thread).
    private final Thread audioThread;
    /// Wake monitor for parking the platform thread cleanly at 0% CPU when suspended or non-push.
    private final Object wakeMonitor = new Object();
    /// Whether the engine has been closed.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// Whether hardware output is currently auto-suspended due to silence.
    private final AtomicBoolean suspended = new AtomicBoolean();
    /// Signals the audio thread that new playback activity requires resuming a stopped session.
    private final AtomicBoolean wakeRequested = new AtomicBoolean();
    /// Guards initial close sequencing cleanly.
    private final boolean externallyDriven;

    /// Initializes the mixer, runs silent warmup, starts the platform thread, and opens the output session on it
    /// so backends with thread-affine COM/MMCSS state (such as WASAPI) initialize and close on the same thread.
    private AudioEngine(AudioConfig config, AudioBackendProvider provider) throws IOException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(provider, "provider");
        this.provider = provider;
        AudioFormat preferred = config.preferredFormat();
        int preferredBuffer = config.resolvedBufferFrames(preferred.sampleRate());
        this.mixer = new AudioMixer(config.maxVoices(), preferred, preferredBuffer);
        this.mixer.warmup(preferred, preferredBuffer, WARMUP_BLOCKS);

        var initDone = new java.util.concurrent.CountDownLatch(1);
        var startGate = new java.util.concurrent.CountDownLatch(1);
        var initSession = new java.util.concurrent.atomic.AtomicReference<@Nullable AudioOutputSession>();
        var initFailure = new java.util.concurrent.atomic.AtomicReference<@Nullable Throwable>();
        this.audioThread = Thread.ofPlatform()
                .name("Oruto-Audio-Output")
                .priority(Thread.MAX_PRIORITY)
                .daemon(true)
                .start(() -> {
                    AudioOutputSession opened;
                    try {
                        opened = provider.openOutput(config, this::renderBlock);
                        if (!opened.isExternallyDriven()) {
                            // Non-push sessions start immediately so deterministic test drivers can step synchronously.
                            opened.start();
                        }
                        initSession.set(opened);
                    } catch (Throwable ex) {
                        initFailure.set(ex);
                        initDone.countDown();
                        return;
                    }
                    initDone.countDown();
                    boolean gateInterrupted = false;
                    while (true) {
                        try {
                            startGate.await();
                            break;
                        } catch (InterruptedException ignored) {
                            gateInterrupted = true;
                        }
                    }
                    if (gateInterrupted) Thread.currentThread().interrupt();
                    runAudioLoop(opened);
                });

        boolean interrupted = false;
        while (true) {
            try {
                initDone.await();
                break;
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();

        @Nullable Throwable failure = initFailure.get();
        if (failure != null) {
            if (failure instanceof IOException io) throw io;
            if (failure instanceof RuntimeException re) throw re;
            if (failure instanceof Error err) throw err;
            throw new IOException("Failed to open audio backend", failure);
        }
        this.session = Objects.requireNonNull(initSession.get());
        AudioFormat actual = session.actualFormat();
        if (config.idleSuspendDelay().isZero()) {
            this.suspendThresholdFrames = Long.MAX_VALUE;
        } else {
            double seconds = config.idleSuspendDelay().toNanos() / 1_000_000_000.0;
            this.suspendThresholdFrames = Math.max(1L, Math.round(seconds * actual.sampleRate()));
        }
        this.externallyDriven = session.isExternallyDriven();
        // Release the audio thread only after all final fields are initialized.
        startGate.countDown();
    }

    /// Opens an engine using the default [AudioConfig] and highest-priority available backend.
    ///
    /// Degrades gracefully to [NullAudioBackendProvider] when no audio hardware is available.
    public static AudioEngine open() throws IOException {
        return open(AudioConfig.defaults());
    }

    /// Opens an engine with `config`, selecting the requested backend or falling back to [NullAudioBackendProvider]
    /// when `config.preferredBackendId()` is `null`.
    public static AudioEngine open(AudioConfig config) throws IOException {
        Objects.requireNonNull(config, "config");
        @Nullable String preferredId = config.preferredBackendId();
        @Nullable AudioBackendProvider selected = AudioBackendRegistry.select(preferredId);
        if (selected == null) {
            if (preferredId != null) {
                throw new IOException("Requested audio backend is unavailable: " + preferredId);
            }
            return new AudioEngine(config, new NullAudioBackendProvider());
        }
        try {
            return new AudioEngine(config, selected);
        } catch (IOException ex) {
            if (preferredId != null || NullAudioBackendProvider.ID.equals(selected.id())) {
                throw ex;
            }
            return new AudioEngine(config, new NullAudioBackendProvider());
        }
    }

    /// Opens an engine bound explicitly to `provider` (for AOT wiring or deterministic tests).
    public static AudioEngine open(AudioConfig config, AudioBackendProvider provider) throws IOException {
        return new AudioEngine(config, provider);
    }

    /// Render wrapper invoking [#mixer] and triggering auto-suspend when silent duration exceeds threshold.
    private int renderBlock(MemorySegment outputBuffer, int frameCount, AudioFormat format) {
        int written = mixer.render(outputBuffer, frameCount, format);
        if (!externallyDriven && suspendThresholdFrames != Long.MAX_VALUE
                && mixer.silentFrames() >= suspendThresholdFrames
                && !suspended.get()) {
            if (suspended.compareAndSet(false, true)) {
                session.stop();
            }
        }
        return written;
    }

    /// Dedicated `MAX_PRIORITY` daemon platform thread loop owning `opened` start/pump/stop/close lifecycle.
    private void runAudioLoop(AudioOutputSession opened) {
        boolean push = opened.isExternallyDriven();
        boolean started = !push;
        try {
            if (push && !closed.get()) {
                // Start push backends on the audio thread so COM/MMCSS affinity applies to this thread.
                opened.start();
                started = true;
            }
            while (!closed.get()) {
                if (!push) {
                    // Non-push backends (NullAudioBackendProvider) sleep at 0% CPU until woken or closed.
                    synchronized (wakeMonitor) {
                        while (!closed.get() && !wakeRequested.getAndSet(false)) {
                            try {
                                wakeMonitor.wait();
                            } catch (InterruptedException ignored) {
                                // Re-check closed flag cleanly.
                            }
                        }
                    }
                    continue;
                }

                if (suspended.get()) {
                    boolean shouldStart = false;
                    synchronized (wakeMonitor) {
                        while (!closed.get() && suspended.get() && !wakeRequested.get()) {
                            try {
                                wakeMonitor.wait();
                            } catch (InterruptedException ignored) {
                                // Re-check state cleanly.
                            }
                        }
                        if (closed.get()) {
                            break;
                        }
                        if (wakeRequested.getAndSet(false) || !suspended.get()) {
                            suspended.set(false);
                            shouldStart = true;
                        }
                    }
                    if (shouldStart) {
                        opened.start();
                    }
                    continue;
                }

                if (suspendThresholdFrames != Long.MAX_VALUE
                        && !mixer.hasPendingActivity()
                        && mixer.silentFrames() >= suspendThresholdFrames) {
                    boolean didSuspend;
                    // Serialize silence-suspend with wakeIfSuspended() so concurrent play() wakeups are never lost.
                    synchronized (wakeMonitor) {
                        if (closed.get() || wakeRequested.getAndSet(false)
                                || mixer.hasPendingActivity()
                                || mixer.silentFrames() < suspendThresholdFrames) {
                            didSuspend = false;
                        } else {
                            opened.stop();
                            suspended.set(true);
                            didSuspend = true;
                        }
                    }
                    if (didSuspend) {
                        continue;
                    }
                }

                try {
                    opened.pump();
                } catch (IOException ex) {
                    // Back off briefly without spinning on transient device errors.
                    LockSupport.parkNanos(5_000_000L);
                }
            }
        } finally {
            if (push) {
                try {
                    if (started) {
                        opened.stop();
                    }
                } finally {
                    opened.close();
                }
            }
        }
    }

    /// Wakes the hardware session if auto-suspended due to previous silence.
    private void wakeIfSuspended() {
        if (closed.get()) {
            return;
        }
        if (externallyDriven) {
            synchronized (wakeMonitor) {
                mixer.markActivity();
                suspended.set(false);
                wakeRequested.set(true);
                wakeMonitor.notifyAll();
            }
        } else {
            mixer.markActivity();
            if (suspended.compareAndSet(true, false)) {
                session.start();
            }
        }
    }

    /// Plays `clip` at unity gain, centered pan, without looping.
    public AudioPlaybackHandle play(AudioClip clip) {
        return play(clip, 1f, 0f, false);
    }

    /// Plays `clip` with the specified gain multiplier, stereo pan (`[-1, 1]`), and loop mode.
    public AudioPlaybackHandle play(AudioClip clip, float volume, float pan, boolean loop) {
        Objects.requireNonNull(clip, "clip");
        if (closed.get()) {
            return AudioPlaybackHandle.inactive(mixer);
        }
        wakeIfSuspended();
        return mixer.play(clip, volume, pan, loop);
    }

    /// Opens a direct low-latency PCM push stream attached to this engine's mixer.
    public AudioOutputStream openStream(AudioFormat format, int ringBufferFrames) {
        Objects.requireNonNull(format, "format");
        if (closed.get()) {
            throw new IllegalStateException("AudioEngine is closed");
        }
        LockFreeAudioRingBuffer ringBuffer = LockFreeAudioRingBuffer.ofAtLeast(
                ringBufferFrames, format.channels(), format.sampleFormat());
        int slotIndex = mixer.attachStream(ringBuffer, format.sampleRate(), format.channels());
        if (slotIndex < 0) {
            ringBuffer.close();
            throw new IllegalStateException("Maximum concurrent audio streams exceeded (" + AudioMixer.MAX_STREAMS + ")");
        }
        return new AudioOutputStream(mixer, slotIndex, format, ringBuffer, this::wakeIfSuspended);
    }

    /// Sets master output gain multiplier (clamped to `[0, 4]`).
    public void setMasterVolume(float volume) {
        mixer.setMasterVolume(volume);
    }

    /// Mutes or unmutes master output.
    public void setMuted(boolean muted) {
        mixer.setMuted(muted);
    }

    /// Stops all currently playing clip voices.
    public void stopAll() {
        mixer.stopAll();
    }

    /// Returns an immutable live telemetry snapshot for diagnostics and profilers.
    public AudioTelemetry telemetry() {
        return new AudioTelemetry(
                provider.id(),
                session.actualFormat(),
                session.actualBufferFrames(),
                session.actualShareMode(),
                session.estimatedLatencyNanos(),
                session.xrunCount(),
                mixer.callbackCount(),
                mixer.callbackMaxNanos(),
                mixer.callbackP99Nanos(),
                mixer.activeVoices(),
                suspended.get()
        );
    }

    /// Enumerates output devices reported by the active backend provider.
    public @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        return provider.enumerateOutputDevices();
    }

    /// Stops output playback, terminates the dedicated audio thread cleanly, and releases all resources.
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        suspended.set(false);
        wakeRequested.set(true);
        synchronized (wakeMonitor) {
            wakeMonitor.notifyAll();
        }
        audioThread.interrupt();
        try {
            audioThread.join(2_000L);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        if (!externallyDriven) {
            try {
                session.stop();
            } finally {
                session.close();
            }
        }
    }
}
