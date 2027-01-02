package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.GPUViewport;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.MemoryLayout.structLayout;
import static java.lang.foreign.ValueLayout.*;

/// By-value Metal and Core Graphics structures for both 64-bit macOS ABIs.
@NotNullByDefault
public final class MetalStructs {
    /// Layouts and writers only.
    private MetalStructs() {}

    /// Three NSUInteger coordinates.
    public static final StructLayout ORIGIN = structLayout(JAVA_LONG.withName("x"), JAVA_LONG.withName("y"),
            JAVA_LONG.withName("z"));
    /// Three NSUInteger dimensions.
    public static final StructLayout SIZE = structLayout(JAVA_LONG.withName("width"), JAVA_LONG.withName("height"),
            JAVA_LONG.withName("depth"));
    /// Contiguous origin and extent.
    public static final StructLayout REGION = structLayout(ORIGIN.withName("origin"), SIZE.withName("size"));
    /// Double-precision viewport, including depth range.
    public static final StructLayout VIEWPORT = structLayout(JAVA_DOUBLE.withName("originX"), JAVA_DOUBLE.withName("originY"),
            JAVA_DOUBLE.withName("width"), JAVA_DOUBLE.withName("height"), JAVA_DOUBLE.withName("znear"), JAVA_DOUBLE.withName("zfar"));
    /// Unsigned pixel scissor.
    public static final StructLayout SCISSOR = structLayout(JAVA_LONG.withName("x"), JAVA_LONG.withName("y"),
            JAVA_LONG.withName("width"), JAVA_LONG.withName("height"));
    /// Linear RGBA doubles.
    public static final StructLayout CLEAR_COLOR = structLayout(JAVA_DOUBLE.withName("red"), JAVA_DOUBLE.withName("green"),
            JAVA_DOUBLE.withName("blue"), JAVA_DOUBLE.withName("alpha"));
    /// CGSize in physical pixels.
    public static final StructLayout CG_SIZE = structLayout(JAVA_DOUBLE.withName("width"), JAVA_DOUBLE.withName("height"));

    /// A single 2D subregion at slice zero.
    public static MemorySegment region(Arena arena, int x, int y, int w, int h) {
        return arena.allocateFrom(JAVA_LONG, x, y, 0, w, h, 1);
    }

    /// Preserves the top-left origin and unit depth range.
    public static MemorySegment viewport(Arena arena, GPUViewport vp) {
        return arena.allocateFrom(JAVA_DOUBLE, vp.x(), vp.y(), vp.width(), vp.height(), 0, 1);
    }

    /// Stores an already clipped scissor.
    public static MemorySegment scissor(Arena arena, int x, int y, int w, int h) {
        return arena.allocateFrom(JAVA_LONG, x, y, w, h);
    }

    /// Encodes a premultiplied linear attachment clear.
    public static MemorySegment clearColor(Arena arena, double r, double g, double b, double a) {
        return arena.allocateFrom(JAVA_DOUBLE, r, g, b, a);
    }

    /// Writes a layer drawable size.
    public static MemorySegment drawableSize(Arena arena, int w, int h) {
        return arena.allocateFrom(JAVA_DOUBLE, w, h);
    }

    /// Starts a blit at the top-left corner.
    public static MemorySegment origin(Arena arena) { return arena.allocate(ORIGIN); }

    /// Full 2D blit extent.
    public static MemorySegment size(Arena arena, int w, int h) {
        return size(arena, w, h, 1);
    }

    /// 3D extent packed as {@code MTLSize} (width, height, depth).
    public static MemorySegment size(Arena arena, int w, int h, int d) {
        return arena.allocateFrom(JAVA_LONG, w, h, d);
    }
}
