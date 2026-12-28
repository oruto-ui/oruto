package org.glavo.oruto.conformance;

import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Sizes, normalized variation locations, and runner configuration matching upstream fauntlet.
@NotNullByDefault
public final class FauntletOptions {
    /// Default ppem sizes; {@code 0.0f} requests unscaled design coordinates.
    public static final float @Unmodifiable [] DEFAULT_PPEM_SIZES = {
            0.0f, 8.0f, 16.0f, 24.8f, 50.0f, 72.0f, 113.0f, 144.0f
    };

    /// Default normalized F2Dot14 coordinates corresponding to {@code [-1.0, -0.32, 0.0, 0.42, 1.0]}.
    public static final short @Unmodifiable [] DEFAULT_VAR_COORDS = {
            -16384, -5243, 0, 6881, 16384
    };

    /// Empty coordinate tuple reused for non-variable faces.
    public static final short @Unmodifiable [] EMPTY_COORDS = new short[0];

    /// Single font instance configuration passed to both FreeType and Oruto.
    @NotNullByDefault
    public record Instance(int faceIndex, float ppem, short @Unmodifiable [] coordsF2Dot14,
                           FauntletHinting.Mode hinting) {
        /// Formats the instance settings for stdout and stderr diagnostics.
        @Override public String toString() {
            return coordsF2Dot14.length == 0
                    ? "<size: " + ppem + ", hinting: " + hinting + ">"
                    : "<size: " + ppem + ", coords: " + Arrays.toString(coordsF2Dot14) + ", hinting: " + hinting + ">";
        }
    }

    /// Runner configuration controlling the comparison matrix and CLI output.
    @NotNullByDefault
    public record Config(float @Unmodifiable [] ppemSizes, short @Unmodifiable [] varCoordsF2Dot14,
                         @Unmodifiable List<FauntletHinting.Mode> hintingModes,
                         boolean printPaths, boolean printInstances, boolean exitOnFail, int workers) {
        /// Defensively snapshots arrays and validates worker count.
        public Config {
            ppemSizes = ppemSizes.clone();
            varCoordsF2Dot14 = varCoordsF2Dot14.clone();
            hintingModes = List.copyOf(hintingModes);
            if (ppemSizes.length == 0) throw new IllegalArgumentException("Expected at least one ppem size");
            if (hintingModes.isEmpty()) throw new IllegalArgumentException("Expected at least one hinting mode");
            if (workers < 1) throw new IllegalArgumentException("Expected a positive worker count");
        }

        /// Builds a default configuration using upstream fauntlet's sizes and normalized variation locations.
        public static Config defaults(@Nullable FauntletHinting.Engine engine,
                                      @Nullable FauntletHinting.Target target) {
            return new Config(DEFAULT_PPEM_SIZES, DEFAULT_VAR_COORDS, FauntletHinting.expand(engine, target),
                    false, false, false, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
        }
    }

    /// Utility class.
    private FauntletOptions() {}
}
