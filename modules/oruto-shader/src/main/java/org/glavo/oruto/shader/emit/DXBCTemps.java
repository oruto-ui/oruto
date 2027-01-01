package org.glavo.oruto.shader.emit;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.PriorityQueue;
import org.glavo.oruto.shader.ir.ShaderType;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.shader.emit.DXBCOperand.*;

/// Linear-scan allocation of consecutive temporary registers for scalar, vector and matrix values.
@NotNullByDefault
final class DXBCTemps {
    /// Live interval in token order. Destinations precede sources within an instruction.
    @NotNullByDefault
    private static final class Interval {
        /// First virtual column and number of columns.
        final int base, count;
        /// First and last references.
        int start = -1, end;
        /// Physical index of the first column.
        int register;

        /// Creates a group with a single lifetime.
        Interval(int base, int count) {
            this.base = base;
            this.count = count;
        }
    }

    /// Maps each virtual register to its group.
    private final ArrayList<Interval> columns = new ArrayList<>();
    /// Groups in order of first use.
    private final ArrayList<Interval> intervals = new ArrayList<>();
    /// Word offsets requiring physical register numbers.
    private final ArrayList<Integer> references = new ArrayList<>();

    /// Reserves one virtual register per column.
    DXBCOperand allocate(ShaderType type) {
        var group = new Interval(columns.size(), type.isMatrix() ? width(type) : 1);
        for (int i = 0; i < group.count; i++) columns.add(group);
        return register(TEMP, group.base, 0, 0, width(type));
    }

    /// Records a source or destination index word.
    void use(int index, int position) {
        var group = columns.get(index);
        if (group.start < 0) {
            group.start = position;
            intervals.add(group);
        }
        group.end = position;
        references.add(position);
    }

    /// Values entering the loop must survive the back edge, including nested loops.
    void closeLoop(int start, int end) {
        for (var group : intervals) {
            if (group.start >= start) break;
            if (group.end >= start) group.end = end;
        }
    }

    /// Rewrites virtual indices in place and returns the exact dcl_temps count.
    int assign(int[] words) {
        int peak = 0;
        var busy = new BitSet();
        var live = new PriorityQueue<Interval>(Comparator.comparingInt(group -> group.end));
        for (var group : intervals) {
            while (!live.isEmpty() && live.element().end < group.start) {
                var expired = live.remove();
                busy.clear(expired.register, expired.register + expired.count);
            }
            int first = busy.nextClearBit(0);
            while (true) {
                int next = busy.nextSetBit(first);
                if (next < 0 || next >= first + group.count) break;
                first = busy.nextClearBit(next);
            }
            group.register = first;
            busy.set(first, first + group.count);
            live.add(group);
            peak = Math.max(peak, first + group.count);
        }
        if (peak > 4096) throw new IllegalArgumentException("SM 5 temporary limit exceeded");
        for (int position : references) {
            var group = columns.get(words[position]);
            words[position] += group.register - group.base;
        }
        return peak;
    }
}
