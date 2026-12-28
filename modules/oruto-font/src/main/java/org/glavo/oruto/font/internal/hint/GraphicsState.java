package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;

/// TrueType registers local to a single program execution.
@NotNullByDefault
final class GraphicsState {
    /// Unit axes in F2Dot14.
    int fx = 16384, fy, px = 16384, py, dx = 16384, dy;
    /// Reference points and zone selectors.
    int rp0, rp1, rp2, zp0 = 1, zp1 = 1, zp2 = 1, loop = 1;
    /// Distance controls in 26.6 units.
    int minimum = 64, cutIn = 68, singleCutIn, singleWidth;
    /// Delta addressing and scan conversion controls.
    int deltaBase = 9, deltaShift = 3, scanControl, scanType, instructControl;
    /// Rounding instruction and super-round parameters.
    int mode = 0x18, period = 64, phase, threshold = 32;
    /// Direction and rendering policy.
    boolean autoFlip = true, smoothMode, backwardsCompatibility;
    /// Per-outline interpolation state.
    boolean iupX, iupY, composite;

    /// Restores persistent prep values and resets per-glyph registers.
    void copyFrom(GraphicsState s, boolean isComposite) {
        fx = px = dx = 16384;
        fy = py = dy = rp0 = rp1 = rp2 = 0;
        zp0 = zp1 = zp2 = loop = 1;
        minimum = s.minimum;
        cutIn = s.cutIn;
        singleCutIn = s.singleCutIn;
        singleWidth = s.singleWidth;
        deltaBase = s.deltaBase;
        deltaShift = s.deltaShift;
        scanControl = s.scanControl;
        scanType = s.scanType;
        instructControl = s.instructControl;
        mode = s.mode;
        period = s.period;
        phase = s.phase;
        threshold = s.threshold;
        autoFlip = s.autoFlip;
        smoothMode = s.smoothMode;
        backwardsCompatibility = s.backwardsCompatibility;
        iupX = iupY = false;
        composite = isComposite;
    }

    /// Whether legacy horizontal grid fitting is suppressed.
    boolean compat() { return smoothMode && backwardsCompatibility; }

    /// Whether both axes have already been interpolated in compatibility mode.
    boolean locked() { return compat() && iupX && iupY; }

    /// Rounds using the active distance policy.
    int round(int value) { return FixedMath.round(value, mode, period, phase, threshold); }

    /// Projects a current displacement.
    int project(int x, int y) { return FixedMath.dot2Dot14(x, y, px, py); }

    /// Projects an original displacement.
    int dual(int x, int y) { return FixedMath.dot2Dot14(x, y, dx, dy); }

    /// Resolves a 16.16 movement coefficient. Nearly perpendicular axes prohibit movement.
    int movement(int component) {
        int dot = (px * fx + py * fy + 8192) >> 14;
        if (dot >= 16382) return component * 4;
        if (Math.abs(dot) < 1024) return 0;
        return (component << 16) / dot;
    }
}
