package org.glavo.oruto.conformance;

import org.glavo.oruto.font.*;
import org.jetbrains.annotations.*;
import java.util.List;

/// Independent check counts and per-size grayscale errors in byte units.
@NotNullByDefault
public record FontParityReport(String name, boolean compact, int checks, int failures,
                               @Unmodifiable List<String> examples, @Unmodifiable List<Coverage> coverage,
                               @Unmodifiable List<NativeCoverage> nativeCoverage) {
    /// Device-space outline and coverage comparisons at one physical size.
    @NotNullByDefault
    public record NativeCoverage(int ppem, int glyphs, int fallbacks, int different, int topology, float maxCoordDelta,
                                 float maxBoundsDelta, double mse, int maxDelta, double lcdMse, int lcdMaxDelta,
                                 int fittedPeak, int firstDifference, String diagnostic) {}

    /// Ink bounds are relative to the shared baseline. Low-DPI results are diagnostic.
    /// Compact differences count LIGHT glyphs with any point or topology mismatch.
    @NotNullByDefault
    public record Coverage(int ppem, int glyphs, int maxDelta, double mse, double worstMse,
                           int topDelta, int baselineDelta, int xHeightDelta, int oversampled, int rasterFailures, int overlapping,
                           int overlapRecoveries, int compactDifferences) {
        /// Peak signal-to-noise ratio for eight-bit coverage.
        public double psnr() {
            return 10 * Math.log10(255.0 * 255 / mse);
        }
    }
}
