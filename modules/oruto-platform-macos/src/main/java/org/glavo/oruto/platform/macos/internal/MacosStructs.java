package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;

/// LP64 AppKit structures passed by value.
@NotNullByDefault
public final class MacosStructs {
    /// Two CGFloat coordinates.
    public static final StructLayout POINT = MemoryLayout.structLayout(JAVA_DOUBLE, JAVA_DOUBLE);
    /// Two CGFloat dimensions.
    public static final StructLayout SIZE = POINT;
    /// Origin followed by size.
    public static final StructLayout RECT = MemoryLayout.structLayout(POINT, SIZE);
    /// UTF-16 location and length.
    public static final StructLayout RANGE = MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG);
    /// Static layouts only.
    private MacosStructs() {}
    /// Packs geometry in native byte order.
    public static MemorySegment box(Arena arena, double... values) {
        return arena.allocateFrom(JAVA_DOUBLE, values);
    }
    /// Reads a CGFloat component.
    public static double at(MemorySegment box, int i) { return box.getAtIndex(JAVA_DOUBLE, i); }
}
