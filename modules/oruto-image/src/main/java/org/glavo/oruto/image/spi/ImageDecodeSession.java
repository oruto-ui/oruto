package org.glavo.oruto.image.spi;

import org.glavo.oruto.image.AuxiliaryItemDescriptor;
import org.glavo.oruto.image.ImageFrame;
import org.glavo.oruto.image.ImageHeader;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Single-consumer cursor. Returned frames outlive this session.
@NotNullByDefault
public interface ImageDecodeSession extends AutoCloseable {
    /// Returns encoded metadata.
    ImageHeader header();

    /// Transfers the next frame to the caller or returns null at the end.
    @Nullable ImageFrame decodeNextFrame();

    /// Decodes a frame by zero-based index.
    ImageFrame decodeFrame(int index);

    /// Decodes a multi-image entry by zero-based index.
    default ImageFrame decodeEntry(int index) {
        return decodeFrame(index);
    }

    /// Restarts sequential decoding.
    void reset();

    /// Lists secondary payloads.
    default @Unmodifiable List<AuxiliaryItemDescriptor> auxiliaryItems() {
        return header().auxiliaryItems();
    }

    /// Opens a borrowed read-only payload when supported.
    default MemorySegment openAuxiliaryData(AuxiliaryItemDescriptor item) {
        throw new UnsupportedOperationException("No auxiliary data");
    }

    /// Releases cursor resources.
    @Override
    void close();
}
