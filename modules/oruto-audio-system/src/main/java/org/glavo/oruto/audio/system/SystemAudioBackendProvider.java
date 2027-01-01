package org.glavo.oruto.audio.system;

import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.spi.AudioBackendProvider;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.glavo.oruto.audio.system.internal.android.AAudioBackend;
import org.glavo.oruto.audio.system.internal.linux.LinuxAudioBackend;
import org.glavo.oruto.audio.system.internal.macos.CoreAudioBackend;
import org.glavo.oruto.audio.system.internal.wasapi.WASAPIAudioBackend;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// OS-native FFM audio output provider dispatching to WASAPI, PulseAudio/ALSA, CoreAudio, or AAudio.
@NotNullByDefault
public final class SystemAudioBackendProvider implements AudioBackendProvider {
    /// Stable provider identifier.
    public static final String ID = "system";
    /// Priority above the pure-Java null fallback.
    public static final int PRIORITY = 100;

    /// Normalized OS name for platform selection.
    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    /// True on Windows hosts.
    private static final boolean WINDOWS = OS.startsWith("windows");
    /// True on macOS / Darwin hosts.
    private static final boolean MACOS = OS.startsWith("mac") || OS.startsWith("darwin");
    /// True on Android runtimes.
    private static final boolean ANDROID = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT).contains("android")
            || System.getProperty("java.runtime.name", "").toLowerCase(Locale.ROOT).contains("android")
            || System.getProperty("java.vm.name", "").toLowerCase(Locale.ROOT).contains("dalvik");
    /// True on desktop/embedded Linux or FreeBSD hosts.
    private static final boolean LINUX = !ANDROID && (OS.startsWith("linux") || OS.startsWith("freebsd"));

    /// Creates a lazy service provider.
    public SystemAudioBackendProvider() {}

    /// Returns `"system"`.
    @Override
    public String id() {
        return ID;
    }

    /// Returns `100`.
    @Override
    public int priority() {
        return PRIORITY;
    }

    /// Probes native library symbols without starting an audio stream.
    @Override
    public boolean isAvailable() {
        if (ValueLayout.ADDRESS.byteSize() != 8) {
            return false;
        }
        try {
            if (WINDOWS) {
                return WASAPIAudioBackend.isAvailable();
            }
            if (MACOS) {
                return CoreAudioBackend.isAvailable();
            }
            if (ANDROID) {
                return AAudioBackend.isAvailable();
            }
            return LINUX && LinuxAudioBackend.isAvailable();
        } catch (LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    /// Enumerates output devices reported by the active OS backend.
    @Override
    public @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        if (!isAvailable()) {
            return List.of();
        }
        try {
            if (WINDOWS) {
                return WASAPIAudioBackend.enumerateOutputDevices();
            }
            if (MACOS) {
                return CoreAudioBackend.enumerateOutputDevices();
            }
            if (ANDROID) {
                return AAudioBackend.enumerateOutputDevices();
            }
            return LinuxAudioBackend.enumerateOutputDevices();
        } catch (LinkageError | RuntimeException unavailable) {
            return List.of();
        }
    }

    /// Opens an output session backed by the current operating system's native audio stack.
    @Override
    public AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        if (!isAvailable()) {
            throw new IOException("System audio backend is unavailable on this platform");
        }
        if (WINDOWS) {
            return WASAPIAudioBackend.openOutput(config, callback);
        }
        if (MACOS) {
            return CoreAudioBackend.openOutput(config, callback);
        }
        if (ANDROID) {
            return AAudioBackend.openOutput(config, callback);
        }
        return LinuxAudioBackend.openOutput(config, callback);
    }
}
