package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.shader.ui.OrutoUiShaders;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Highest supported shader dialect up to Metal 2.1 and its optional second blend output.
@NotNullByDefault
public record MetalLanguageSupport(long languageVersion, boolean supportsDualSourceBlending) {
    /// Metal requires OS X 10.11 or later.
    public static MetalLanguageSupport forVersion(int osMajor, int osMinor) {
        if (osMajor > 10 || osMajor == 10 && osMinor >= 14) return new MetalLanguageSupport(0x20001L, true);
        if (osMajor == 10 && osMinor == 13) return new MetalLanguageSupport(0x20000L, true);
        if (osMajor == 10 && osMinor == 12) return new MetalLanguageSupport(0x10002L, true);
        if (osMajor == 10 && osMinor == 11) return new MetalLanguageSupport(0x10001L, false);
        throw new UnsupportedOperationException("Metal requires macOS 10.11 or later");
    }

    /// Returns whether the accepted library includes LCD stages. Preserves both diagnostics on failure.
    public boolean compileUi(BiConsumer<String, Boolean> compiler) {
        if (supportsDualSourceBlending) {
            try {
                compiler.accept(OrutoUiShaders.mslSource(), true);
                return true;
            } catch (IllegalStateException rejected) {
                try {
                    compiler.accept(OrutoUiShaders.mslSourceWithoutLcd(), false);
                } catch (IllegalStateException failure) {
                    if (failure != rejected) failure.addSuppressed(rejected);
                    throw failure;
                }
                return false;
            }
        }
        compiler.accept(OrutoUiShaders.mslSourceWithoutLcd(), false);
        return false;
    }
}
