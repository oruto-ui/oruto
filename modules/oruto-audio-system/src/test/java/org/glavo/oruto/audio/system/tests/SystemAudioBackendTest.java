package org.glavo.oruto.audio.system.tests;

import java.io.IOException;
import java.util.List;
import java.util.ServiceLoader;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.AudioLatencyMode;
import org.glavo.oruto.audio.spi.AudioBackendProvider;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.system.SystemAudioBackendProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Smoke and live silent-output verification for [SystemAudioBackendProvider].
@NotNullByDefault
final class SystemAudioBackendTest {
    @Test
    void discoveredViaServiceLoaderAndEnumeratesSafely() {
        boolean found = false;
        for (AudioBackendProvider provider : ServiceLoader.load(AudioBackendProvider.class)) {
            if (provider instanceof SystemAudioBackendProvider) {
                found = true;
                assertEquals(SystemAudioBackendProvider.ID, provider.id());
                List<AudioDeviceInfo> devices = provider.enumerateOutputDevices();
                assertNotNull(devices);
            }
        }
        assertTrue(found, "SystemAudioBackendProvider must be registered in ServiceLoader");
    }

    @Test
    void pumpsFourSilentBlocksWhenHardwareIsPresent() throws IOException {
        var provider = new SystemAudioBackendProvider();
        Assumptions.assumeTrue(provider.isAvailable(), "System audio backend unavailable");
        List<AudioDeviceInfo> devices = provider.enumerateOutputDevices();
        Assumptions.assumeTrue(!devices.isEmpty(), "No audio output devices available on this host");

        AudioConfig config = AudioConfig.builder()
                .latencyMode(AudioLatencyMode.INTERACTIVE)
                .build();
        try (AudioOutputSession session = provider.openOutput(config, (buf, frames, fmt) -> {
            buf.fill((byte) 0);
            return frames;
        })) {
            assertTrue(session.actualBufferFrames() > 0);
            assertTrue(session.estimatedLatencyNanos() > 0L);
            assertNotNull(session.actualFormat());
            session.start();
            for (int i = 0; i < 4; i++) {
                session.pump();
            }
            session.stop();
            assertFalse(session.isRunning());
        }
    }
}
