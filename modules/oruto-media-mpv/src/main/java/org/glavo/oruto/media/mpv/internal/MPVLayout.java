package org.glavo.oruto.media.mpv.internal;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.*;

/// Pointer-dependent offsets in libmpv's C structures.
@NotNullByDefault
public record MPVLayout(int pointerBytes) {
    /// Current process ABI.
    static final MPVLayout HOST = new MPVLayout(Math.toIntExact(ADDRESS.byteSize()));

    /// Only ILP32, LLP64 and LP64 are supported.
    public MPVLayout {
        if (pointerBytes != 4 && pointerBytes != 8) throw new IllegalArgumentException("Invalid pointer size");
    }

    /// Length of each render parameter including pointer alignment.
    public int parameterSize() { return 2 * pointerBytes; }
    /// Offset of the render parameter payload.
    public int parameterData() { return pointerBytes; }
    /// Offset of the event reply identifier after two 32-bit fields.
    public int replyId() { return 8; }
    /// Offset of the event payload after the reply identifier.
    public int eventData() { return 16; }
    /// Offset of the property format after its name pointer.
    public int propertyFormat() { return pointerBytes; }
    /// Offset of the aligned property data pointer.
    public int propertyData() { return 2 * pointerBytes; }
    /// Offset of the end-file error after the reason.
    public int endError() { return 4; }

    /// Populates one element of a zero-terminated parameter array.
    void parameter(MemorySegment params, int index, int type, MemorySegment value) {
        long offset = (long) index * parameterSize();
        params.set(JAVA_INT, offset, type);
        params.set(ADDRESS, offset + parameterData(), value);
    }
}
