package org.glavo.oruto.audio;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import org.glavo.oruto.audio.spi.NullAudioBackendProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Deterministic lifecycle tests using [NullAudioBackendProvider] block stepping.
@NotNullByDefault
final class AudioEngineLifecycleTest {
    @Test
    void autoSuspendsOnSilenceAndWakesOnPlay() throws IOException {
        var provider = new NullAudioBackendProvider();
        AudioConfig config = AudioConfig.builder()
                .preferredFormat(AudioFormat.STEREO_48K_FLOAT)
                .explicitBufferFrames(256)
                .idleSuspendDelay(Duration.ofNanos(Math.round(512.0 * 1_000_000_000.0 / 48_000.0)))
                .build();

        try (AudioEngine engine = AudioEngine.open(config, provider)) {
            var driver = provider.activeDriver();
            assertNotNull(driver);
            assertTrue(driver.isRunning());
            assertFalse(engine.telemetry().suspended());

            // Two silent blocks reach the 512-frame idle threshold -> auto-suspend.
            driver.stepBlock();
            assertFalse(engine.telemetry().suspended());
            driver.stepBlock();
            assertTrue(engine.telemetry().suspended());
            assertFalse(driver.isRunning());

            // Playing a clip wakes the hardware session immediately.
            float[] tone = new float[512];
            Arrays.fill(tone, 0.5f);
            AudioClip clip = AudioClip.fromFloatPCM(tone, 48_000, 2);
            engine.play(clip);
            assertFalse(engine.telemetry().suspended());
            assertTrue(driver.isRunning());

            driver.stepBlock();
            float[] rendered = driver.lastBlockFloat();
            assertEquals(0.5f, rendered[0], 1e-4f);
            assertEquals(0.5f, rendered[1], 1e-4f);
        }
    }

    @Test
    void streamsContinuousPcmAndTracksTelemetry() throws IOException {
        var provider = new NullAudioBackendProvider();
        AudioConfig config = AudioConfig.builder()
                .explicitBufferFrames(64)
                .idleSuspendDelay(Duration.ZERO)
                .build();

        try (AudioEngine engine = AudioEngine.open(config, provider)) {
            var driver = provider.activeDriver();
            assertNotNull(driver);

            try (AudioOutputStream stream = engine.openStream(AudioFormat.STEREO_48K_FLOAT, 256)) {
                float[] chunk = new float[128]; // 64 stereo frames
                for (int i = 0; i < 64; i++) {
                    chunk[i * 2] = 0.3f;
                    chunk[i * 2 + 1] = -0.3f;
                }
                assertEquals(64, stream.write(chunk, 0, 64));
                assertEquals(64, stream.bufferedFrames());

                driver.stepBlock();
                float[] rendered = driver.lastBlockFloat();
                assertEquals(0.3f, rendered[0], 1e-4f);
                assertEquals(-0.3f, rendered[1], 1e-4f);
                assertEquals(0, stream.bufferedFrames());

                assertEquals(64, stream.write(chunk, 0, 64));
                stream.flush();
                driver.stepBlock();
                assertEquals(0f, driver.lastBlockFloat()[0], 1e-6f);
            }

            driver.simulateXrun(3L);
            AudioTelemetry telemetry = engine.telemetry();
            assertEquals(NullAudioBackendProvider.ID, telemetry.backendId());
            assertEquals(64, telemetry.actualBufferFrames());
            assertEquals(3L, telemetry.xrunCount());
            assertEquals(2L, telemetry.callbackCount());
            assertTrue(telemetry.callbackMaxNanos() >= 0L);
            assertTrue(telemetry.callbackP99Nanos() >= 0L);
            assertFalse(telemetry.suspended());
        }
    }

    @Test
    void closeTerminatesDedicatedAudioThreadWithoutLeaks() throws IOException, InterruptedException {
        var provider = new NullAudioBackendProvider();
        long before = countAudioThreads();
        AudioEngine engine = AudioEngine.open(AudioConfig.defaults(), provider);
        assertTrue(countAudioThreads() >= before + 1);
        var driver = provider.activeDriver();
        assertNotNull(driver);

        engine.close();
        engine.close(); // idempotent
        assertTrue(driver.isClosed());

        long deadline = System.nanoTime() + 1_000_000_000L;
        while (countAudioThreads() > before && System.nanoTime() < deadline) {
            Thread.sleep(10L);
        }
        assertEquals(before, countAudioThreads(), "Oruto-Audio-Output thread leaked after close()");
    }

    /// Stress-tests concurrent silence-suspend and play() wakeups on a push backend without losing wakeups.
    @Test
    void pushBackendNeverLosesWakeupDuringConcurrentSuspend() throws IOException, InterruptedException {
        var openThread = new java.util.concurrent.atomic.AtomicReference<Thread>();
        var closeThread = new java.util.concurrent.atomic.AtomicReference<Thread>();
        var pumps = new java.util.concurrent.atomic.AtomicInteger();
        var running = new java.util.concurrent.atomic.AtomicBoolean();
        var provider = new org.glavo.oruto.audio.spi.AudioBackendProvider() {
            @Override public String id() { return "stress-push"; }
            @Override public int priority() { return 0; }
            @Override public boolean isAvailable() { return true; }
            @Override public java.util.List<AudioDeviceInfo> enumerateOutputDevices() { return java.util.List.of(); }
            @Override public org.glavo.oruto.audio.spi.AudioOutputSession openOutput(
                    AudioConfig config, org.glavo.oruto.audio.spi.AudioRenderCallback callback) {
                openThread.set(Thread.currentThread());
                var arena = java.lang.foreign.Arena.ofShared();
                var buffer = arena.allocate(64L * 8L);
                return new org.glavo.oruto.audio.spi.AudioOutputSession() {
                    @Override public AudioFormat actualFormat() { return AudioFormat.STEREO_48K_FLOAT; }
                    @Override public int actualBufferFrames() { return 64; }
                    @Override public AudioShareMode actualShareMode() { return AudioShareMode.SHARED; }
                    @Override public long estimatedLatencyNanos() { return 1_000_000L; }
                    @Override public boolean isExternallyDriven() { return true; }
                    @Override public void start() { running.set(true); }
                    @Override public void stop() { running.set(false); }
                    @Override public void pump() {
                        callback.render(buffer, 64, AudioFormat.STEREO_48K_FLOAT);
                        pumps.incrementAndGet();
                        java.util.concurrent.locks.LockSupport.parkNanos(200_000L);
                    }
                    @Override public boolean isRunning() { return running.get(); }
                    @Override public long xrunCount() { return 0L; }
                    @Override public void close() {
                        closeThread.set(Thread.currentThread());
                        running.set(false);
                        arena.close();
                    }
                };
            }
        };

        AudioConfig config = AudioConfig.builder()
                .preferredFormat(AudioFormat.STEREO_48K_FLOAT)
                .explicitBufferFrames(64)
                .idleSuspendDelay(Duration.ofNanos(1L))
                .build();
        float[] tone = new float[128];
        Arrays.fill(tone, 0.25f);
        AudioClip clip = AudioClip.fromFloatPCM(tone, 48_000, 2);

        try (AudioEngine engine = AudioEngine.open(config, provider)) {
            for (int i = 0; i < 40; i++) {
                int before = pumps.get();
                engine.play(clip);
                long deadline = System.nanoTime() + 1_000_000_000L;
                while (pumps.get() == before && System.nanoTime() < deadline) {
                    Thread.sleep(1L);
                }
                assertTrue(pumps.get() > before, "Lost wakeup on iteration " + i);
            }
        }
        assertSame(openThread.get(), closeThread.get(),
                "Push backend openOutput and close must execute on the same audio thread for COM pairing");
    }

    /// Counts live platform threads named `Oruto-Audio-Output`.
    private static long countAudioThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && "Oruto-Audio-Output".equals(t.getName()))
                .count();
    }
}
