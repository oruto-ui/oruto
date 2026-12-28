package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.font.FontFace;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.internal.hint.TrueTypeEngine.Definition;

/// Font-wide definitions shared across sizes and variation instances.
@NotNullByDefault
public final class TrueTypeFontProgram {
    /// Validated maximum profile.
    final TrueTypeLimits limits;
    /// Optional programs and control value tables.
    final @Nullable MemorySegment prep, cvt, cvar;
    /// Definitions preserved from the font program.
    final @Nullable Definition @Unmodifiable [] functions, instructions;
    /// Failed programs permanently disable grid fitting on this face.
    final boolean valid;

    /// Runs fpgm once, in isolation from all size state.
    public TrueTypeFontProgram(FontFace face, TrueTypeLimits limits) {
        this.limits = limits;
        prep = face.tableData(PREP);
        cvt = face.tableData(CVT);
        cvar = face.tableData(CVAR);
        var e = new TrueTypeEngine();
        e.configure(limits, 0);
        e.functions = new Definition[limits.functions()];
        e.axes = face.variationAxes().size();
        e.remaining = TrueTypeLimits.MAX_FPGM_PREP_STEPS;
        @Nullable var program = face.tableData(FPGM);
        boolean success = false;
        try {
            if (program != null) e.run(program, 0, program.byteSize());
            success = true;
        } catch (HintFailure ignored) {
            // The validated design outline remains usable.
        }
        valid = success;
        functions = e.functions;
        instructions = e.instructions;
    }
}
