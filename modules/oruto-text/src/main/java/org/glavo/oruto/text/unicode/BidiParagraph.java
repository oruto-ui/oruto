package org.glavo.oruto.text.unicode;

import org.glavo.oruto.text.TextDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable paragraph levels indexed by UTF-16 offset, reusable for different line widths.
@SuppressWarnings("exports")
@NotNullByDefault
public final class BidiParagraph {
    /// Direction of the first paragraph.
    private final TextDirection direction;
    /// Source length in UTF-16 units.
    private final int length;
    /// Resolved levels, empty for the unidirectional LTR fast path.
    private final byte @Unmodifiable [] levels;
    /// Paragraph level in bit one and line-end L1 reset eligibility in bit zero.
    private final byte @Unmodifiable [] reset;

    /// Takes ownership of the resolver's finished arrays.
    BidiParagraph(TextDirection direction, int length, byte[] levels, byte[] reset) {
        this.direction = direction;
        this.length = length;
        this.levels = levels;
        this.reset = reset;
    }

    /// Returns the requested or auto-detected base direction.
    public TextDirection resolvedBaseDirection() {
        return direction;
    }

    /// Returns the paragraph direction at a UTF-16 offset, including after hard separators.
    public TextDirection baseDirectionAt(int index) {
        Objects.checkIndex(index, length);
        return isPureLtr() || reset[index] < 2 ? TextDirection.LTR : TextDirection.RTL;
    }

    /// Returns the resolved level before any soft line breaks.
    public byte levelAt(int index) {
        Objects.checkIndex(index, length);
        return isPureLtr() ? 0 : levels[index];
    }

    /// Whether all resolved levels are zero with an LTR base.
    public boolean isPureLtr() {
        return direction == TextDirection.LTR && levels.length == 0;
    }

    /// Returns runs in visual order for a single line, using half-open logical UTF-16 indices.
    /// Whitespace at the new line end uses the paragraph level even on a soft wrap.
    public @Unmodifiable List<BidiRun> visualRuns(int start, int end) {
        Objects.checkFromToIndex(start, end, length);
        if (start == end) return List.of();
        if (isPureLtr()) return List.of(new BidiRun(start, end, (byte) 0));

        int tail = end;
        while (tail > start && (reset[tail - 1] & 1) != 0) tail--;
        var runs = new ArrayList<BidiRun>();
        int maximum = 0;
        int minimumOdd = 127;
        for (int i = start; i < end;) {
            byte level = lineLevel(i, tail);
            int first = i++;
            while (i < end && lineLevel(i, tail) == level) i++;
            runs.add(new BidiRun(first, i, level));
            maximum = Math.max(maximum, level);
            if ((level & 1) != 0) minimumOdd = Math.min(minimumOdd, level);
        }
        // L2 reverses the order of runs. Odd runs are read backwards by the caller.
        for (int level = maximum; level >= minimumOdd; level--) {
            for (int i = 0; i < runs.size();) {
                if (runs.get(i).level() < level) {
                    i++;
                    continue;
                }
                int first = i++;
                while (i < runs.size() && runs.get(i).level() >= level) i++;
                for (int a = first, b = i - 1; a < b; a++, b--) Collections.swap(runs, a, b);
            }
        }
        return List.copyOf(runs);
    }

    /// Applies L1 without mutating the reusable levels.
    private byte lineLevel(int index, int tail) {
        return index < tail ? levels[index] : (byte) (reset[index] >>> 1);
    }
}
