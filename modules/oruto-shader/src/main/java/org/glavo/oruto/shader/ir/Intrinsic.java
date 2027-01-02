package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Target-independent numeric operations.
@NotNullByDefault
public enum Intrinsic {
    ABS, MIN, MAX, CLAMP, SATURATE, MIX, STEP, FLOOR, CEIL, FRACT, SQRT, POW, DOT, LENGTH, FWIDTH, ALL, ANY
}
