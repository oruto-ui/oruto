package org.glavo.oruto.font.internal;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.font.internal.Bytes.*;

import java.nio.ByteBuffer;
import java.util.function.IntUnaryOperator;

/// Checked TrueType locations and composite component references.
@NotNullByDefault
public final class GlyphData {
    private GlyphData() {}

    /// Expands short or long loca entries with monotonicity and range checks.
    public static int[] locations(ByteBuffer loca, int format, int count, int length) {
        require(format == 0 || format == 1);
        require(loca.remaining() >= (count + 1) * (format == 0 ? 2 : 4));
        int[] positions = new int[count + 1];
        for (int i = 0; i <= count; i++) {
            int offset = format == 0 ? Short.toUnsignedInt(loca.getShort()) * 2 : loca.getInt();
            require(offset >= (i == 0 ? 0 : positions[i - 1]) && offset <= length);
            positions[i] = offset;
        }
        return positions;
    }

    /// Consumes all components and returns whether instructions follow.
    static boolean components(ByteBuffer glyph, IntUnaryOperator visit, boolean rewrite) {
        int flags;
        boolean instructions = false;
        do {
            flags = Short.toUnsignedInt(glyph.getShort());
            int id = visit.applyAsInt(Short.toUnsignedInt(glyph.getShort()));
            if (rewrite) glyph.putShort(glyph.position() - 2, (short)id);
            int transform = flags & 0xc8;
            require(Integer.bitCount(transform) <= 1);
            int length = ((flags & 1) != 0 ? 4 : 2) + (transform == 8 ? 2 : transform == 64 ? 4 : transform == 128 ? 8 : 0);
            require(glyph.remaining() >= length);
            glyph.position(glyph.position() + length);
            instructions |= (flags & 256) != 0;
        } while ((flags & 32) != 0);
        return instructions;
    }

    /// Walks a single glyph without following references outside its own slice.
    public static void visit(ByteBuffer glyph, IntUnaryOperator visitor, boolean rewrite) {
        if (glyph.remaining() == 0) return;
        require(glyph.remaining() >= 10);
        if (glyph.getShort() >= 0) return;
        glyph.position(10);
        try {
            if (components(glyph, visitor, rewrite)) require(Short.toUnsignedInt(glyph.getShort()) <= glyph.remaining());
        } catch (java.nio.BufferUnderflowException ex) {
            require(false);
        }
    }

    /// Validates all roots once, returning offsets for hmtx reconstruction.
    static int[] validate(ByteBuffer glyf, ByteBuffer loca, int format, int count) {
        int[] offsets = locations(loca, format, count, glyf.remaining());
        var depths = new int[count];
        for (int id = 0; id < count; id++) include(glyf, offsets, depths, id, 0);
        return offsets;
    }

    /// A negative depth marks a node on the current DFS path.
    public static int include(ByteBuffer glyf, int[] positions, int[] depths, int id, int level) {
        require(level <= 64 && id >= 0 && id < depths.length && depths[id] >= 0);
        if (depths[id] == 0) {
            depths[id] = -1;
            var glyph = glyf.slice(positions[id], positions[id + 1] - positions[id]);
            int[] height = {1};
            visit(glyph, child -> {
                height[0] = Math.max(height[0], 1 + include(glyf, positions, depths, child, level + 1));
                return child;
            }, false);
            depths[id] = height[0];
        }
        require(level + depths[id] <= 65);
        return depths[id];
    }
}
