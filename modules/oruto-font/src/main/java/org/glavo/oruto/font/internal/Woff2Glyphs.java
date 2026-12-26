package org.glavo.oruto.font.internal;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.font.internal.Bytes.*;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import static org.glavo.oruto.font.internal.Woff2Decoder.*;

/// Independent cursors for the seven transformed glyph streams.
@NotNullByDefault
final class Woff2Glyphs {
    final byte[] glyf, loca;
    private final ByteBuffer points, flags, coords, components, boxes, instructions;
    private ByteBuffer xs = ByteBuffer.allocate(4096), ys = ByteBuffer.allocate(4096);
    private ByteBuffer simple = ByteBuffer.allocate(4096);
    private byte[] codes = new byte[1024];

    /// Ensures the destination buffer can accept at least extra bytes while preserving position.
    private static ByteBuffer ensure(ByteBuffer buffer, int extra) {
        int needed = buffer.position() + extra;
        if (needed <= buffer.capacity()) return buffer;
        int capacity = Math.max(needed, buffer.capacity() * 2);
        var grown = ByteBuffer.allocate(capacity);
        buffer.flip();
        grown.put(buffer);
        return grown;
    }

    Woff2Glyphs(ByteBuffer data, int count, int format, int budget) {
        require(data.remaining() >= 36 && data.getShort() == 0);
        int options = ushort(data);
        require(options <= 1 && count == ushort(data) && format == ushort(data) && format <= 1);
        data.position(36);
        var contours = stream(data, 0);
        points = stream(data, 1);
        flags = stream(data, 2);
        coords = stream(data, 3);
        components = stream(data, 4);
        boxes = stream(data, 5);
        instructions = stream(data, 6);
        var explicit = take(boxes, ((count + 31) / 32) * 4);
        require(data.remaining() == (options == 0 ? 0 : (count + 7) / 8));
        var overlap = data.slice();
        int step = format == 0 ? 2 : 4;
        var offsets = ByteBuffer.allocate((count + 1) * step).position(step);
        var out = new ByteArrayOutputStream();
        for (int id = 0; id < count; id++) {
            int n = contours.getShort();
            boolean bbox = bit(explicit, id);
            simple.clear();
            if (n == -1) {
                require(bbox);
                simple.putShort((short)-1).put(take(boxes, 8));
                int from = components.position();
                boolean hinted = GlyphData.components(components, child -> index(child, count), false);
                var chunk = components.slice(from, components.position() - from);
                require(chunk.remaining() <= budget - out.size() - 10);
                out.write(simple.array(), 0, 10);
                out.write(chunk.array(), chunk.arrayOffset(), chunk.remaining());
                simple.clear();
                if (hinted) hints();
            } else if (n > 0) simple(n, bbox, options != 0 && bit(overlap, id));
            else require(n == 0 && !bbox);
            require(simple.position() <= budget - out.size());
            out.write(simple.array(), 0, simple.position());
            if (format == 0) {
                if ((out.size() & 1) != 0) out.write(0);
                require(out.size() <= 131070);
                offsets.putShort((short)(out.size() / 2));
            } else offsets.putInt(out.size());
        }
        require(!contours.hasRemaining() && !points.hasRemaining() && !flags.hasRemaining()
                && !coords.hasRemaining() && !components.hasRemaining() && !boxes.hasRemaining()
                && !instructions.hasRemaining());
        glyf = out.toByteArray();
        loca = offsets.array();
    }

    private static ByteBuffer stream(ByteBuffer data, int i) {
        return take(data, data.getInt(8 + i * 4));
    }

    private static boolean bit(ByteBuffer bits, int i) {
        return (bits.get(i / 8) & (128 >> (i % 8))) != 0;
    }

    private void hints() {
        int size = uint255(coords);
        simple = ensure(simple, 2 + size);
        simple.putShort((short)size).put(take(instructions, size));
    }

    private static int signed(int flag, int value) {
        return (flag & 1) == 0 ? -value : value;
    }

    private static ByteBuffer encode(ByteBuffer axis, int delta, int shortFlag, int[] outFlag) {
        if (delta == 0) {
            outFlag[0] = shortFlag << 3;
            return axis;
        }
        if (Math.abs(delta) <= 255) {
            axis = ensure(axis, 1);
            axis.put((byte)Math.abs(delta));
            outFlag[0] = delta < 0 ? shortFlag : shortFlag * 9;
            return axis;
        }
        axis = ensure(axis, 2);
        axis.putShort((short)delta);
        outFlag[0] = 0;
        return axis;
    }

    /// Converts WOFF2 triplets to separate TrueType coordinate planes.
    private void simple(int n, boolean bbox, boolean overlap) {
        simple = ensure(simple, 10 + n * 2);
        simple.putShort((short)n).position(10);
        int count = 0;
        for (int i = 0; i < n; i++) {
            int length = uint255(points);
            count += length;
            require(length > 0 && count <= 65536);
            simple.putShort((short)(count - 1));
        }
        if (codes.length < count) codes = new byte[Math.max(count, codes.length * 2)];
        int x = 0, y = 0, left = 32767, right = -32768, top = -32768, bottom = 32767;
        int[] xFlag = new int[1], yFlag = new int[1];
        xs.clear();
        ys.clear();
        for (int i = 0; i < count; i++) {
            int raw = octet(flags), flag = raw & 127, dx, dy;
            if (flag < 10) {
                dx = 0;
                dy = signed(flag, ((flag & 14) << 7) + octet(coords));
            } else if (flag < 20) {
                dx = signed(flag, (((flag - 10) & 14) << 7) + octet(coords));
                dy = 0;
            } else if (flag < 84) {
                int b = octet(coords), k = flag - 20;
                dx = signed(flag, 1 + (k & 48) + (b >> 4));
                dy = signed(flag >> 1, 1 + ((k & 12) << 2) + (b & 15));
            } else if (flag < 120) {
                int k = flag - 84;
                dx = signed(flag, 1 + (k / 12 << 8) + octet(coords));
                dy = signed(flag >> 1, 1 + (k % 12 / 4 << 8) + octet(coords));
            } else if (flag < 124) {
                int bits = (ushort(coords) << 8) + octet(coords);
                dx = signed(flag, bits >> 12);
                dy = signed(flag >> 1, bits & 4095);
            } else {
                dx = signed(flag, ushort(coords));
                dy = signed(flag >> 1, ushort(coords));
            }
            require((short)dx == dx && (short)dy == dy);
            x += dx;
            y += dy;
            require((short)x == x && (short)y == y);
            left = Math.min(left, x);
            right = Math.max(right, x);
            bottom = Math.min(bottom, y);
            top = Math.max(top, y);
            xs = encode(xs, dx, 2, xFlag);
            ys = encode(ys, dy, 4, yFlag);
            codes[i] = (byte)((raw < 128 ? 1 : 0) | xFlag[0] | yFlag[0]
                    | (i == 0 && overlap ? 64 : 0));
        }
        int end = simple.position();
        simple.position(2);
        if (bbox) simple.put(take(boxes, 8));
        else simple.putShort((short)left).putShort((short)bottom).putShort((short)right).putShort((short)top);
        simple.position(end);
        hints();
        for (int i = 0; i < count;) {
            int j = i + 1;
            while (j < count && j - i < 256 && codes[j] == codes[i]) j++;
            if (j == i + 1) {
                simple = ensure(simple, 1);
                simple.put(codes[i]);
            } else {
                simple = ensure(simple, 2);
                simple.put((byte)(codes[i] | 8)).put((byte)(j - i - 1));
            }
            i = j;
        }
        xs.flip();
        ys.flip();
        simple = ensure(simple, xs.remaining() + ys.remaining());
        simple.put(xs).put(ys);
    }
}
