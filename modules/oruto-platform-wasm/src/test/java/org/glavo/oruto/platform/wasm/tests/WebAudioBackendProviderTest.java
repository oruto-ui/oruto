package org.glavo.oruto.platform.wasm.tests;

import java.io.IOException;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.platform.wasm.WebAudioBackendProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies [WebAudioBackendProvider] degrades cleanly when no browser `AudioContext` exists.
@NotNullByDefault
final class WebAudioBackendProviderTest {
    @Test
    void unavailableOutsideBrowserRuntime() {
        var provider = new WebAudioBackendProvider();
        assertEquals(WebAudioBackendProvider.ID, provider.id());
        assertFalse(provider.isAvailable());
        assertTrue(provider.enumerateOutputDevices().isEmpty());
        assertThrows(IOException.class,
                () -> provider.openOutput(AudioConfig.defaults(), (buf, frames, fmt) -> 0));
    }
}
