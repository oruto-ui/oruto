package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.font.*;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.font.internal.Bytes.*;
import static org.glavo.oruto.font.internal.hint.TrueTypeEngine.Definition;

/// Immutable result of scaling the CVT and executing prep for one instance, size and policy.
@NotNullByDefault
final class HintingSizeSnapshot {
    /// Device size in 26.6 units and design scale.
    final int size, scale;
    /// Selected behavior.
    final OutlineHinting mode;
    /// Post-prep storage and control values.
    final int @Unmodifiable [] storage, cvt;
    /// Checked function and instruction bodies.
    final @Nullable Definition @Unmodifiable [] functions, instructions;
    /// Persistent graphics defaults.
    final GraphicsState defaults;
    /// Invalid or inhibited sizes bypass hinting.
    final boolean skip;
    /// Normalized instance and full axis count.
    final VariationCoordinates coords;
    /// Includes axes with implicit default coordinates.
    final int axes;

    /// Builds a private workspace and freezes it after successful preparation.
    HintingSizeSnapshot(TrueTypeFontProgram font, FontFace face, int size, OutlineHinting mode) {
        this.size = size;
        this.mode = mode;
        axes = face.variationAxes().size();
        coords = face.variations();
        scale = FixedMath.divFix(size, font.limits.unitsPerEm());
        var e = new TrueTypeEngine();
        e.axes = axes;
        e.coords = coords;
        e.scale = scale;
        e.ppem = (size + 32) >> 6;
        e.functions = font.functions.clone();
        e.instructions = font.instructions.clone();
        e.g.smoothMode = e.g.backwardsCompatibility = mode == OutlineHinting.SMOOTH;
        boolean disabled = true;
        try {
            long bytes = font.cvt == null ? 0 : font.cvt.byteSize();
            require(bytes <= 131072 && (bytes & 1) == 0);
            e.configure(font.limits, (int) bytes / 2);
            if (font.cvt != null) {
                for (int i = 0; i < e.cvtCount; i++) e.cvt[i] = s16(font.cvt, i * 2);
                if (!coords.isDefault() && font.cvar != null) CvarTable.apply(font.cvar, axes, coords, e.cvt);
                for (int i = 0; i < e.cvtCount; i++) e.cvt[i] = FixedMath.scaleFUnit(e.cvt[i], scale);
            }
            e.remaining = TrueTypeLimits.MAX_FPGM_PREP_STEPS;
            if (font.prep != null) e.run(font.prep, 0, font.prep.byteSize());
            disabled = (e.g.instructControl & 1) != 0;
        } catch (HintFailure | CorruptFontException ignored) {
            // Cache this failure with the same key as a successful preparation.
        }
        skip = disabled;
        storage = e.storage;
        cvt = e.cvt;
        functions = e.functions;
        instructions = e.instructions;
        defaults = (e.g.instructControl & 2) == 0 ? e.g : new GraphicsState();
        defaults.smoothMode = e.g.smoothMode;
        defaults.backwardsCompatibility = e.g.backwardsCompatibility;
    }
}
