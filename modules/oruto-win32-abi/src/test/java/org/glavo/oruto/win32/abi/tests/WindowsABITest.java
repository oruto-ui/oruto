package org.glavo.oruto.win32.abi.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.win32.abi.WindowsABI;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Verifies the default native calling convention.
@NotNullByDefault
final class WindowsABITest {
    /// A 64-bit runtime needs no options and callers receive independent arrays.
    @Test void defaultConvention() {
        assumeTrue(ValueLayout.ADDRESS.byteSize() == 8);
        assertTrue(WindowsABI.isSupported());
        WindowsABI.requireSupported();
        var options = WindowsABI.options();
        assertEquals(0, options.length);
        assertNotSame(options, WindowsABI.options());
    }
}
