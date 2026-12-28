package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Capped workspace limits and scaling policy from maxp and head.
@NotNullByDefault
public record TrueTypeLimits(int unitsPerEm, int headFlags, int twilight, int storage,
                             int functions, int instructions, int stack) {
    /// Upper bounds for variable-sized workspace arrays.
    static final int MAX_STACK = 8192, MAX_STORAGE = 8192, MAX_FUNCTION_DEFS = 4096,
            MAX_INSTRUCTION_DEFS = 256, MAX_TWILIGHT_POINTS = 4096;
    /// Maximum nested function invocations.
    static final int MAX_CALL_DEPTH = 32;
    /// Instruction allowance per font or size program.
    static final int MAX_FPGM_PREP_STEPS = 1_000_000;
    /// Shared instruction allowance for a glyph and all its components.
    static final int MAX_GLYPH_STEPS = 100_000;

    /// Uses conservative defaults for abbreviated maximum profiles.
    public static TrueTypeLimits read(MemorySegment maxp, int units, int flags) {
        if (maxp.byteSize() < 32 || word(maxp, 0) != 0x10000)
            return new TrueTypeLimits(units, flags, 32, 64, 64, 16, 256);
        return new TrueTypeLimits(units, flags, Math.min(MAX_TWILIGHT_POINTS, u16(maxp, 16)),
                Math.min(MAX_STORAGE, u16(maxp, 18)), Math.min(MAX_FUNCTION_DEFS, u16(maxp, 20)),
                Math.min(MAX_INSTRUCTION_DEFS, u16(maxp, 22)), Math.clamp(u16(maxp, 24), 256, MAX_STACK));
    }
}
