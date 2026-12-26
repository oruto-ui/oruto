package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Target-independent numeric operations.
@NotNullByDefault
@SuppressWarnings("exports")
public enum Intrinsic {
    ABS, MIN, MAX, CLAMP, SATURATE, MIX, STEP, FLOOR, CEIL, FRACT, SQRT, POW, DOT, LENGTH, ALL, ANY
}
