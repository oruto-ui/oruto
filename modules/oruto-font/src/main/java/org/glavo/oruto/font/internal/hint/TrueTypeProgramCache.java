package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.font.*;
import org.jetbrains.annotations.Nullable;

/// Bounded per-instance LRU. Hits use primitive keys and allocate no wrappers.
@NotNullByDefault
public final class TrueTypeProgramCache {
    /// Font-wide execution result.
    private final TrueTypeFontProgram program;
    /// Most recently used first.
    private final @Nullable HintingSizeSnapshot[] sizes = new HintingSizeSnapshot[16];

    /// Shares the same definitions across all instances.
    public TrueTypeProgramCache(TrueTypeFontProgram program) { this.program = program; }

    /// Resolves the size and initializes one caller-owned workspace.
    public synchronized boolean begin(FontFace face, int size, OutlineHinting mode, TrueTypeHintState state) {
        if (!program.valid || size <= 0 || size > 65535 * 64) return false;
        if ((program.limits.headFlags() & 8) != 0) size = Math.max(64, (size + 32) & ~63);
        int i = 0;
        @Nullable HintingSizeSnapshot entry = null;
        while (i < sizes.length) {
            entry = sizes[i];
            if (entry == null || entry.size == size && entry.mode == mode) break;
            i++;
        }
        if (i == sizes.length || entry == null) {
            entry = new HintingSizeSnapshot(program, face, size, mode);
            i = Math.min(i, sizes.length - 1);
        }
        System.arraycopy(sizes, 0, sizes, 1, i);
        sizes[0] = entry;
        if (entry.skip) return false;
        state.begin(program.limits, entry);
        return true;
    }
}
