package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.font.*;
import java.util.List;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.glavo.oruto.font.tests.TrueTypeHintingVmTest.*;

/// Invalid program state must never expose a partially fitted outline.
@NotNullByDefault
final class TrueTypeHintingSafetyTest {
    /// Compares both policies with the exact unhinted result at a fractional size.
    private static void fallback(TestFontBuilder builder) {
        var face = FontFace.parse(builder.build());
        var expected = probe(face, 0, 13.25f, OutlineHinting.NONE);
        for (var mode : List.of(OutlineHinting.SMOOTH, OutlineHinting.STRONG)) {
            var result = probe(face, 0, 13.25f, mode);
            assertEquals(expected.count, result.count);
            assertEquals(expected.y, result.y);
            assertEquals(expected.top, result.top);
            assertEquals(expected.right, result.right);
        }
    }

    /// A failing instruction after a successful movement rolls back the entire contour.
    @Test void invalidOperands() {
        for (var invalid : List.of(bytes(0x21), bytes(0xb1, 1, 0, 0x62), bytes(0xb0, 42, 0x45),
                bytes(0xb0, 16, 0x43), bytes(0xb0, 8, 0x2e), bytes(0xb0, 1, 0x34),
                bytes(0xb0, 0, 0x16, 0xb0, 8, 0x2e), bytes(0x41, 1, 7), bytes(0xb2, 0),
                bytes(0xb0, 1, 0x58), bytes(0xb0, 1, 0x2c), bytes(0xb0, 30, 0x1c))) {
            fallback(font(cat(bytes(0, 0xb1, 0, 64, 0x48), invalid)));
        }
    }

    /// Instruction, operand and invocation budgets are independent.
    @Test void limits() {
        fallback(font(bytes(0xb8, 255, 253, 0x1c)));
        fallback(font(cat(bytes(0x40, 255), new byte[255], bytes(0xb1, 1, 2))));
        fallback(font(bytes(0xb0, 0, 0x2b)).put(FPGM,
                bytes(0xb0, 0, 0x2c, 0xb0, 1, 0x2b, 0x2d, 0xb0, 1, 0x2c, 0xb0, 0, 0x2b, 0x2d)));
        fallback(font(bytes(0, 0xb0, 2, 0x2f)).put(PREP, bytes(0x21)));
        fallback(font(bytes(0, 0xb0, 2, 0x2f)).put(FPGM, bytes(0xb0, 1, 0x2c)));
    }
}
