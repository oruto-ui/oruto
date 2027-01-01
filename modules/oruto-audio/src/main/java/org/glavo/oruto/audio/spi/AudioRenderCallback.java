package org.glavo.oruto.audio.spi;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.audio.AudioFormat;
import org.jetbrains.annotations.NotNullByDefault;

/// Real-time audio rendering callback invoked to fill an interleaved output buffer.
///
/// Implementations must avoid heap allocation, blocking, and lock acquisition.
@FunctionalInterface
@NotNullByDefault
public interface AudioRenderCallback {
    /// Writes up to `frameCount` interleaved frames into `outputBuffer`.
    ///
    /// @param outputBuffer target buffer sized for at least `frameCount * format.bytesPerFrame()` bytes
    /// @param frameCount requested number of frames to render
    /// @param format negotiated output PCM format
    /// @return number of frames written (`0..frameCount`)
    int render(MemorySegment outputBuffer, int frameCount, AudioFormat format);
}
