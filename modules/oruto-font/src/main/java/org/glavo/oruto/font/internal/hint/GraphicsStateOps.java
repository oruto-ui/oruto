package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.internal.hint.FixedMath.*;
import static org.glavo.oruto.font.internal.hint.HintFailure.*;

/// Axis, reference, rounding and scan conversion controls.
@NotNullByDefault
final class GraphicsStateOps {
    /// No instances.
    private GraphicsStateOps() {}

    /// Constructs a parallel or perpendicular unit axis.
    private static void line(TrueTypeEngine e, int x, int y, int op) {
        if ((op & 1) != 0 && (x | y) != 0) normalizeVector(-y, x, e.vector);
        else normalizeVector(x, y, e.vector);
    }

    /// Resolves projection and freedom vectors from axes, point pairs or stack values.
    private static void vector(TrueTypeEngine e, int op) {
        var g = e.g;
        int[] v = e.vector;
        if (op < 6) {
            v[0] = (op & 1) << 14;
            v[1] = 16384 - v[0];
        } else if (op == 10 || op == 11) {
            int y = (short) e.pop();
            normalizeVector((short) e.pop(), y, v);
        } else {
            Zone a = e.zone(g.zp1), b = e.zone(g.zp2);
            int j = b.point(e.pop()), i = a.point(e.pop());
            if (op >= 0x86) {
                line(e, a.ox[i] - b.ox[j], a.oy[i] - b.oy[j], op);
                g.dx = v[0];
                g.dy = v[1];
            }
            line(e, a.x[i] - b.x[j], a.y[i] - b.y[j], op);
        }
        if (op <= 1 || op == 4 || op == 5 || op == 8 || op == 9 || op == 11) {
            g.fx = v[0];
            g.fy = v[1];
            if (op > 1) return;
        }
        g.px = v[0];
        g.py = v[1];
        if (op < 0x86) {
            g.dx = g.px;
            g.dy = g.py;
        }
    }

    /// Decodes super rounding in 2.14 before reducing to 26.6.
    private static void superRound(GraphicsState g, int op, int selector) {
        int grid = op == 0x76 ? 16384 : 11585;
        int period = switch (selector & 192) {
            case 0 -> grid / 2;
            case 128 -> grid * 2;
            default -> grid;
        };
        int t = selector & 15;
        g.mode = op;
        g.period = period >> 8;
        g.phase = ((selector >> 4) & 3) * period >> 10;
        g.threshold = (t == 0 ? period - 1 : (t - 4) * period / 8) >> 8;
    }

    /// Updates one group of registers.
    static void execute(TrueTypeEngine e, int op) {
        var g = e.g;
        switch (op) {
            case 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 0x86, 0x87 -> vector(e, op);
            case 12, 13 -> {
                e.push(op == 12 ? g.px : g.fx);
                e.push(op == 12 ? g.py : g.fy);
            }
            case 14 -> {
                g.fx = g.px;
                g.fy = g.py;
            }
            case 0x10 -> g.rp0 = e.pop();
            case 0x11 -> g.rp1 = e.pop();
            case 0x12 -> g.rp2 = e.pop();
            case 0x13 -> g.zp0 = checked(e.pop(), 2);
            case 0x14 -> g.zp1 = checked(e.pop(), 2);
            case 0x15 -> g.zp2 = checked(e.pop(), 2);
            case 0x16 -> g.zp0 = g.zp1 = g.zp2 = checked(e.pop(), 2);
            case 0x17 -> g.loop = checked(e.pop(), 65536);
            case 0x18, 0x19, 0x3d, 0x7a, 0x7c, 0x7d -> g.mode = op;
            case 0x1a -> g.minimum = e.pop();
            case 0x1d -> g.cutIn = e.pop();
            case 0x1e -> g.singleCutIn = e.pop();
            case 0x1f -> g.singleWidth = mulFix(e.pop(), e.scale);
            case 0x4d, 0x4e -> g.autoFlip = op == 0x4d;
            case 0x5e -> g.deltaBase = e.pop();
            case 0x5f -> g.deltaShift = checked(e.pop(), 7);
            case 0x76, 0x77 -> superRound(g, op, e.pop());
            case 0x85 -> g.scanControl = e.pop();
            case 0x8d -> g.scanType = e.pop();
            case 0x8e -> {
                int selector = e.pop(), value = e.pop();
                check(selector >= 1 && selector <= 3);
                int bit = 1 << (selector - 1);
                if (value != 0 && value != bit) return;
                if (!e.inGlyph) g.instructControl = (g.instructControl & ~bit) | value;
                if (selector == 3) g.backwardsCompatibility = value == 0;
            }
            default -> throw INVALID;
        }
    }
}
