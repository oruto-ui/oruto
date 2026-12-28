package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.internal.hint.FixedMath.*;
import static org.glavo.oruto.font.internal.hint.HintFailure.*;
import static org.glavo.oruto.font.internal.hint.Zone.*;

/// Point measurement, alignment, interpolation and displacement instructions.
@NotNullByDefault
final class OutlineMovementOps {
    /// No instances.
    private OutlineMovementOps() {}

    /// Measures the projected distance from b to a.
    private static int distance(GraphicsState g, Zone a, int i, Zone b, int j) {
        return g.project(a.x[i] - b.x[j], a.y[i] - b.y[j]);
    }

    /// Projects before scaling when both endpoints have design coordinates.
    private static int original(TrueTypeEngine e, Zone a, int i, Zone b, int j) {
        if (a == e.twilight || b == e.twilight)
            return e.g.dual(a.ox[i] - b.ox[j], a.oy[i] - b.oy[j]);
        int value = e.g.dual(a.ux[i] - b.ux[j], a.uy[i] - b.uy[j]);
        return e.g.composite ? value : mulFix(value, e.scale);
    }

    /// Applies single-width substitution before grid rounding.
    private static int width(GraphicsState g, int v) {
        return Math.abs(Math.abs((long) v) - g.singleWidth) < g.singleCutIn
                ? v < 0 ? -g.singleWidth : g.singleWidth : v;
    }

    /// Moves relative to rp0 using a design distance or a CVT entry.
    static void relative(TrueTypeEngine e, int op) {
        var g = e.g;
        Zone a = e.zone(g.zp0), b = e.zone(g.zp1);
        boolean indirect = op >= 0xe0;
        int index = indirect ? e.pop() : -1;
        int value = index == -1 ? 0 : e.cvt[checked(index, e.cvtCount)];
        int i = b.point(e.pop()), r = a.point(g.rp0);
        if (indirect && b == e.twilight) {
            b.x[i] = b.ox[i] = a.ox[r] + mulDiv(value, g.fx, 16384);
            b.y[i] = b.oy[i] = a.oy[r] + mulDiv(value, g.fy, 16384);
        }
        int old = indirect ? g.dual(b.ox[i] - a.ox[r], b.oy[i] - a.oy[r]) : original(e, b, i, a, r);
        int target = width(g, indirect ? value : old);
        if (indirect && g.autoFlip && (old ^ target) < 0) target = -target;
        if ((op & 4) != 0) {
            if (indirect && a == b && Math.abs((long) target - old) > g.cutIn) target = old;
            target = g.round(target);
        }
        if ((op & 8) != 0) target = old < 0 ? Math.min(target, -g.minimum) : Math.max(target, g.minimum);
        b.move(g, i, target - distance(g, b, i, a, r));
        g.rp1 = r;
        g.rp2 = i;
        if ((op & 16) != 0) g.rp0 = i;
    }

    /// Fits an absolute coordinate, optionally using a control value.
    private static void absolute(TrueTypeEngine e, int op) {
        var g = e.g;
        Zone z = e.zone(g.zp0);
        boolean indirect = op >= 0x3e;
        int value = indirect ? e.cvt[checked(e.pop(), e.cvtCount)] : 0;
        int i = z.point(e.pop());
        if (indirect && z == e.twilight) {
            z.x[i] = z.ox[i] = mulDiv(value, g.fx, 16384);
            z.y[i] = z.oy[i] = mulDiv(value, g.fy, 16384);
        }
        int old = g.project(z.x[i], z.y[i]);
        if (!indirect || (op & 1) != 0 && Math.abs((long) value - old) > g.cutIn) value = old;
        z.move(g, i, ((op & 1) == 0 ? value : g.round(value)) - old);
        g.rp0 = g.rp1 = i;
    }

    /// Applies point and control-value exceptions for a single ppem band.
    private static void delta(TrueTypeEngine e, int op) {
        var g = e.g;
        Zone z = e.zone(g.zp0);
        int base = g.deltaBase + (op == 0x5d ? 0 : op < 0x73 ? op - 0x70 : op - 0x73) * 16;
        int n = e.pop();
        check(n >= 0 && n <= e.top / 2);
        e.charge(n);
        while (n-- > 0) {
            int i = checked(e.pop(), op < 0x73 ? z.count : e.cvtCount), arg = e.pop();
            if (base + ((arg >> 4) & 15) != e.ppem) continue;
            int step = (arg & 15) - 8;
            int amount = (step >= 0 ? step + 1 : step) * (64 >> g.deltaShift);
            if (op >= 0x73) e.cvt[i] += amount;
            else if (canShift(g, z, i)) z.move(g, i, amount);
        }
    }

    /// Compatibility mode limits pixel exceptions to vertical anchors and component shifts.
    private static boolean canShift(GraphicsState g, Zone z, int i) {
        return !g.compat() || !g.locked() && (g.composite && g.fy != 0 || (z.flags[i] & Y) != 0);
    }

    /// Shifts selected points, a contour or a complete zone by an anchor displacement.
    private static void shift(TrueTypeEngine e, int op) {
        var g = e.g;
        Zone z = e.zone(g.zp2);
        if (op == 0x38) {
            int amount = e.pop();
            int dx = mulDiv(amount, g.fx, 16384), dy = mulDiv(amount, g.fy, 16384);
            for (int n = e.loop(); n > 0; n--) {
                int i = z.point(e.pop());
                if (g.zp0 == 0 || g.zp1 == 0 || g.zp2 == 0 || canShift(g, z, i))
                    z.shift(g, i, dx, dy, true);
            }
            return;
        }
        boolean first = (op & 1) != 0;
        Zone ref = e.zone(first ? g.zp0 : g.zp1);
        int r = ref.point(first ? g.rp1 : g.rp2);
        int d = g.project(ref.x[r] - ref.ox[r], ref.y[r] - ref.oy[r]);
        int dx = mulFix(d, g.movement(g.fx)), dy = mulFix(d, g.movement(g.fy));
        if (op < 0x34) {
            for (int n = e.loop(); n > 0; n--) z.shift(g, z.point(e.pop()), dx, dy, true);
            return;
        }
        boolean contour = op < 0x36;
        int index = e.pop();
        if (!contour) z = e.zone(checked(index, 2));
        int from = 0, to = z == e.twilight ? z.count : Math.max(0, z.count - 4);
        if (contour) {
            checked(index, z == e.twilight ? 1 : z.contours);
            if (index > 0) from = z.ends[index - 1] + 1;
            if (z != e.twilight) to = z.ends[index] + 1;
        }
        e.charge(to - from);
        for (int i = from; i < to; i++) if (ref != z || r != i) z.shift(g, i, dx, dy, contour);
    }

    /// Interpolates points against rp1 and rp2 using their original separation.
    private static void interpolate(TrueTypeEngine e, Zone a, Zone b, Zone z) {
        var g = e.g;
        int r = a.point(g.rp1), s = b.point(g.rp2);
        boolean twilight = a == e.twilight || b == e.twilight || z == e.twilight;
        int old = twilight ? g.dual(b.ox[s] - a.ox[r], b.oy[s] - a.oy[r])
                : g.dual(b.ux[s] - a.ux[r], b.uy[s] - a.uy[r]);
        int current = distance(g, b, s, a, r);
        for (int n = e.loop(); n > 0; n--) {
            int i = z.point(e.pop());
            int d = twilight ? g.dual(z.ox[i] - a.ox[r], z.oy[i] - a.oy[r])
                    : g.dual(z.ux[i] - a.ux[r], z.uy[i] - a.uy[r]);
            z.move(g, i, (old == 0 ? d : mulDiv(d, current, old)) - distance(g, z, i, a, r));
        }
    }

    /// Intersects two projected lines or averages nearly parallel endpoints.
    private static void intersect(TrueTypeEngine e, Zone a, Zone b, Zone z) {
        int l = a.point(e.pop()), k = a.point(e.pop()), j = b.point(e.pop()), i = b.point(e.pop());
        int p = z.point(e.pop());
        int ax = b.x[j] - b.x[i], ay = b.y[j] - b.y[i], bx = a.x[l] - a.x[k], by = a.y[l] - a.y[k];
        int cross = mulDiv(ax, by, 64) - mulDiv(ay, bx, 64);
        int dot = mulDiv(ax, bx, 64) + mulDiv(ay, by, 64);
        if (19L * Math.abs((long) cross) > Math.abs((long) dot)) {
            int t = mulDiv(a.x[k] - b.x[i], by, 64) - mulDiv(a.y[k] - b.y[i], bx, 64);
            z.x[p] = b.x[i] + mulDiv(ax, t, cross);
            z.y[p] = b.y[i] + mulDiv(ay, t, cross);
        } else {
            z.x[p] = (b.x[i] + b.x[j] + a.x[k] + a.x[l]) / 4;
            z.y[p] = (b.y[i] + b.y[j] + a.y[k] + a.y[l]) / 4;
        }
        z.flags[p] |= X | Y;
    }

    /// Dispatches measurement and point operations with checked zone references.
    static void execute(TrueTypeEngine e, int op) {
        var g = e.g;
        Zone a = e.zone(g.zp0), b = e.zone(g.zp1), z = e.zone(g.zp2);
        switch (op) {
            case 0x0f -> intersect(e, a, b, z);
            case 0x27 -> {
                int j = a.point(e.pop()), i = b.point(e.pop());
                int d = distance(g, a, j, b, i) / 2;
                b.move(g, i, d);
                a.move(g, j, -d);
            }
            case 0x29 -> a.flags[a.point(e.pop())] &= (byte) ~((g.fx != 0 ? X : 0) | (g.fy != 0 ? Y : 0));
            case 0x2e, 0x2f, 0x3e, 0x3f -> absolute(e, op);
            case 0x30, 0x31 -> {
                if (g.locked()) return;
                e.charge(e.glyph.count);
                e.glyph.interpolate(op == 0x31);
                if (op == 0x31) g.iupX = true;
                else g.iupY = true;
            }
            case 0x32, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38 -> shift(e, op);
            case 0x39 -> interpolate(e, a, b, z);
            case 0x3a, 0x3b -> {
                int d = e.pop(), i = b.point(e.pop()), r = a.point(g.rp0);
                if (b == e.twilight) {
                    b.x[i] = b.ox[i] = a.ox[r] + mulFix(d, g.movement(g.fx));
                    b.y[i] = b.oy[i] = a.oy[r] + mulFix(d, g.movement(g.fy));
                }
                b.move(g, i, d - distance(g, b, i, a, r));
                g.rp1 = r;
                g.rp2 = i;
                if (op == 0x3b) g.rp0 = i;
            }
            case 0x3c -> {
                int r = a.point(g.rp0);
                for (int n = e.loop(); n > 0; n--) {
                    int i = b.point(e.pop());
                    b.move(g, i, distance(g, a, r, b, i));
                }
            }
            case 0x46, 0x47 -> {
                int i = z.point(e.pop());
                e.push(op == 0x46 ? g.project(z.x[i], z.y[i]) : g.dual(z.ox[i], z.oy[i]));
            }
            case 0x48 -> {
                int value = e.pop(), i = z.point(e.pop());
                z.move(g, i, value - g.project(z.x[i], z.y[i]));
                if (z == e.twilight) {
                    z.ox[i] = z.x[i];
                    z.oy[i] = z.y[i];
                }
            }
            case 0x49, 0x4a -> {
                int j = b.point(e.pop()), i = a.point(e.pop());
                e.push(op == 0x49 ? distance(g, a, i, b, j) : original(e, a, i, b, j));
            }
            case 0x5d, 0x71, 0x72, 0x73, 0x74, 0x75 -> delta(e, op);
            case 0x80 -> {
                for (int n = e.loop(); n > 0; n--) {
                    int i = e.glyph.point(e.pop());
                    if (!g.locked()) e.glyph.flags[i] ^= ON;
                }
            }
            case 0x81, 0x82 -> {
                int last = e.glyph.point(e.pop()), first = e.glyph.point(e.pop());
                e.charge(last - first + 1);
                if (!g.locked()) for (int i = first; i <= last; i++) {
                    if (op == 0x81) e.glyph.flags[i] |= ON;
                    else e.glyph.flags[i] &= ~ON;
                }
            }
            default -> throw INVALID;
        }
    }
}
