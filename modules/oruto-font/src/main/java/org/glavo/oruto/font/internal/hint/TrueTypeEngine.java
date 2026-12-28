package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.font.internal.hint.TrueTypeLimits.*;
import static org.glavo.oruto.font.internal.hint.HintFailure.*;

/// Bounded bytecode dispatch with separate operand and invocation stacks.
@NotNullByDefault
final class TrueTypeEngine extends ProgramScanner {
    /// A checked body ending immediately before ENDF.
    record Definition(MemorySegment table, long first, long limit) {}

    /// Function bodies by identifier.
    @Nullable Definition[] functions = new Definition[0];
    /// Instruction bodies by opcode.
    @Nullable Definition[] instructions = new Definition[256];
    /// Current execution profile.
    TrueTypeLimits limits = new TrueTypeLimits(0, 0, 0, 0, 0, 0, 0);
    /// Mutable graphics registers.
    final GraphicsState g = new GraphicsState();
    /// Virtual and ordinary points.
    final Zone twilight = new Zone(), glyph = new Zone();
    /// Normalization result.
    final int[] vector = new int[2];
    /// Size storage, control values and operand stack.
    int[] storage = {}, cvt = {}, stack = {};
    /// Design coordinates for GETVARIATION.
    VariationCoordinates coords = VariationCoordinates.DEFAULT;
    /// Device size, scaling factor, variation dimensions and logical stack lengths.
    int ppem, scale, axes, cvtCount, top;
    /// Whether definitions are forbidden.
    boolean inGlyph;
    /// Active frame count.
    private int depth;
    /// Caller tables.
    private final @Nullable MemorySegment[] callers = new MemorySegment[MAX_CALL_DEPTH];
    /// Caller cursor ranges.
    private final long[] starts = new long[MAX_CALL_DEPTH], returns = new long[MAX_CALL_DEPTH],
            ends = new long[MAX_CALL_DEPTH];
    /// Remaining repetitions at each level.
    private final int[] repetitions = new int[MAX_CALL_DEPTH];

    /// Reserves capacity without inheriting logical limits from a previous font.
    void configure(TrueTypeLimits profile, int count) {
        limits = profile;
        cvtCount = count;
        if (stack.length < profile.stack()) stack = new int[profile.stack()];
        if (cvt.length < count) cvt = new int[count];
        if (storage.length < profile.storage()) storage = new int[profile.storage()];
        twilight.clear(profile.twilight());
    }

    /// Resolves an already validated zone pointer.
    Zone zone(int id) { return id == 0 ? twilight : glyph; }

    /// Retrieves the top operand.
    int pop() {
        check(top > 0);
        return stack[--top];
    }

    /// Appends a value within the declared stack limit.
    void push(int value) {
        check(top < limits.stack());
        stack[top++] = value;
    }

    /// Consumes a loop count before a variable-arity operation.
    int loop() {
        int count = g.loop;
        check(count >= 0 && count <= top);
        charge(count);
        g.loop = 1;
        return count;
    }

    /// Captures a definition without executing its body.
    void define(boolean instruction) {
        check(!inGlyph && depth == 0);
        @Nullable Definition[] defs = instruction ? instructions : functions;
        int id = checked(pop(), defs.length);
        if (instruction && defs[id] == null) {
            int free = limits.instructions();
            for (@Nullable var entry : defs) if (entry != null) free--;
            check(free > 0);
        }
        long first = pc;
        while (skip() != 0x2d) { /* Skip the body. */ }
        defs[id] = new Definition(code, first, pc - 1);
    }

    /// Enters a checked function, optionally multiple times.
    void call(@Nullable Definition body, int count) {
        check(body != null && count >= 0 && depth < MAX_CALL_DEPTH);
        if (count == 0) return;
        callers[depth] = code;
        starts[depth] = start;
        returns[depth] = pc;
        ends[depth] = end;
        repetitions[depth++] = count;
        code = body.table;
        pc = start = body.first;
        end = body.limit;
    }

    /// Executes a whole program without Java recursion, including empty LOOPCALL bodies.
    void run(MemorySegment program, long offset, long length) {
        check(offset >= 0 && length >= 0 && offset <= program.byteSize() - length);
        code = program;
        start = pc = offset;
        end = offset + length;
        top = depth = 0;
        validate();
        while (true) {
            if (pc == end) {
                if (depth == 0) return;
                charge(1);
                if (--repetitions[depth - 1] > 0) pc = start;
                else {
                    code = java.util.Objects.requireNonNull(callers[--depth]);
                    callers[depth] = null;
                    start = starts[depth];
                    pc = returns[depth];
                    end = ends[depth];
                }
                continue;
            }
            charge(1);
            int op = read();
            if (op >= 0xc0) OutlineMovementOps.relative(this, op);
            else if (op >= 0xb0 || op == 0x40 || op == 0x41) StackAndStorageOps.push(this, op);
            else switch (op) {
                case 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x42, 0x43, 0x44, 0x45, 0x70, 0x8a ->
                        StackAndStorageOps.execute(this, op);
                case 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14,
                     0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19, 0x1a, 0x1d, 0x1e, 0x1f,
                     0x3d, 0x4d, 0x4e, 0x5e, 0x5f, 0x76, 0x77, 0x7a, 0x7c, 0x7d, 0x85, 0x86, 0x87, 0x8d, 0x8e ->
                        GraphicsStateOps.execute(this, op);
                case 0x0f, 0x27, 0x29, 0x2e, 0x2f, 0x30, 0x31, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37,
                     0x38, 0x39, 0x3a, 0x3b, 0x3c, 0x3e, 0x3f, 0x46, 0x47, 0x48, 0x49, 0x4a,
                     0x5d, 0x71, 0x72, 0x73, 0x74, 0x75, 0x80, 0x81, 0x82 -> OutlineMovementOps.execute(this, op);
                default -> ArithmeticAndFlowOps.execute(this, op);
            }
        }
    }

    /// Drops a component's frames without replenishing the shared glyph budget.
    void discardProgram() {
        code = MemorySegment.NULL;
        top = 0;
        while (depth > 0) callers[--depth] = null;
    }

    /// Releases borrowed font tables even after a failed nested call.
    void release() {
        discardProgram();
        functions = instructions = EMPTY;
        coords = VariationCoordinates.DEFAULT;
    }

    /// Empty definition set used while idle.
    private static final @Nullable Definition @Unmodifiable [] EMPTY = new Definition[0];
}
