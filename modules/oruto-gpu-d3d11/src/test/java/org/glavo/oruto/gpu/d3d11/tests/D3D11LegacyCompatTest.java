package org.glavo.oruto.gpu.d3d11.tests;

import java.lang.foreign.Arena;
import java.util.HexFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.gpu.d3d11.internal.D3D11SwapchainDesc.*;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Checks DXGI byte layouts without loading Direct3D.
@NotNullByDefault
class D3D11LegacyCompatTest {
    /// Includes the Win64 HWND alignment gap and trailing padding.
    @Test void legacyDescriptor() {
        try (var arena = Arena.ofConfined()) {
            long hwnd = 0x12345678abcdef01L;
            var desc = DISCARD.build(arena, 640, 480, hwnd, false);
            assertEquals(72, desc.byteSize());
            assertEquals(0, desc.address() % 8);
            assertEquals(hwnd, desc.get(JAVA_LONG, 48));
            assertArrayEquals(new int[]{640, 480, 0, 1, 87, 0, 0, 1, 0, 0x30, 1, 0},
                    desc.asSlice(0, 48).toArray(JAVA_INT));
            assertArrayEquals(new int[]{1, 0, 0, 0}, desc.asSlice(56).toArray(JAVA_INT));
        }
    }

    /// Both flip modes support native size and stretch with identical usage flags.
    @Test void flipDescriptors() {
        try (var arena = Arena.ofConfined()) {
            for (var mode : java.util.List.of(FLIP_DISCARD, FLIP_SEQUENTIAL)) {
                for (int scaling = 0; scaling <= 1; scaling++) {
                    var desc = mode.build(arena, 800, 600, 0, scaling == 0);
                    assertEquals(48, desc.byteSize());
                    assertArrayEquals(new int[]{800, 600, 87, 0, 1, 0, 0x30, 2, scaling,
                            mode == FLIP_DISCARD ? 4 : 3, 3, 0}, desc.toArray(JAVA_INT));
                }
            }
        }
    }

    /// The first three GUID fields are little-endian, followed by eight ordered bytes.
    @Test void factoryIdentifiers() {
        try (var arena = Arena.ofConfined()) {
            var hex = HexFormat.of();
            assertEquals("78ae0a776ff2ba4da829253c83d1b387", hex.formatHex(DISCARD.factoryId(arena).toArray(JAVA_BYTE)));
            assertEquals("1c3ac85072e0484c87b03630fa36a6d0",
                    hex.formatHex(FLIP_DISCARD.factoryId(arena).toArray(JAVA_BYTE)));
        }
    }
}
