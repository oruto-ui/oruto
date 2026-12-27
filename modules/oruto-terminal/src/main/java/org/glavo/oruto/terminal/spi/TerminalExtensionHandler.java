package org.glavo.oruto.terminal.spi;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional receiver for bounded control strings not consumed by the emulator.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TerminalExtensionHandler {
    /// Handles an operating system command without its numeric prefix.
    default boolean onOsc(int code, String payload) { return false; }

    /// Handles a device string with its introducer parameters and final byte.
    default boolean onDcs(String header, byte[] payload) { return false; }

    /// Handles an application program command without the framing bytes.
    default boolean onApc(byte[] payload) { return false; }
}
