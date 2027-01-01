package org.glavo.oruto.audio.system.internal.linux;

import java.io.IOException;
import java.util.List;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Linux/FreeBSD audio backend preferring PulseAudio/PipeWire and falling back to direct ALSA (KMS-ready).
@NotNullByDefault
public final class LinuxAudioBackend {
    /// Utility class.
    private LinuxAudioBackend() {}

    /// Returns `true` when either PulseAudio (`libpulse-simple.so.0`) or ALSA (`libasound.so.2`) is available.
    public static boolean isAvailable() {
        return PulseAudioBackend.isAvailable() || ALSAAudioBackend.isAvailable();
    }

    /// Returns a default output device descriptor reflecting available Linux audio stacks.
    public static @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        if (!isAvailable()) {
            return List.of();
        }
        boolean exclusive = ALSAAudioBackend.isAvailable();
        String name = PulseAudioBackend.isAvailable()
                ? "PulseAudio / PipeWire Default Output"
                : "ALSA Default Output";
        return List.of(new AudioDeviceInfo(
                "default",
                name,
                true,
                AudioFormat.STEREO_48K_FLOAT,
                64,
                4096,
                exclusive
        ));
    }

    /// Opens PulseAudio/PipeWire in shared mode, falling back to ALSA for exclusive or daemon-less KMS hosts.
    public static AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        if (config.shareMode() == AudioShareMode.EXCLUSIVE) {
            if (!ALSAAudioBackend.isAvailable()) {
                throw new IOException("Exclusive Linux audio output requires ALSA (libasound.so.2)");
            }
            return ALSAAudioBackend.openOutput(config, callback);
        }
        if (PulseAudioBackend.isAvailable()) {
            try {
                return PulseAudioBackend.openOutput(config, callback);
            } catch (IOException pulseError) {
                if (ALSAAudioBackend.isAvailable()) {
                    return ALSAAudioBackend.openOutput(config, callback);
                }
                throw pulseError;
            }
        }
        return ALSAAudioBackend.openOutput(config, callback);
    }
}
