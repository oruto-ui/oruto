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

    /// Counts live platform threads named `Oruto-Audio-Output`.
    private static long countAudioThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && "Oruto-Audio-Output".equals(t.getName()))
                .count();
    }
}
