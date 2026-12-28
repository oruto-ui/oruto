package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.internal.hint.HintFailure.*;
import static org.glavo.oruto.font.internal.hint.FixedMath.*;

/// Numeric, conditional, function and device queries.
@NotNullByDefault
final class ArithmeticAndFlowOps {
    /// No instances.
    private ArithmeticAndFlowOps() {}

    /// Reports only capabilities selected by the program.
    private static int info(TrueTypeEngine e, int selector) {
        int result = (selector & 1) != 0 ? e.g.smoothMode ? 40 : 35 : 0;
        if ((selector & 8) != 0 && !e.coords.isDefault()) result |= 0x400;
        return e.g.smoothMode ? result | ((selector & 0x1de0) << 7) : result;
    }

    /// Evaluates a binary instruction with operands in push order.
    private static int binary(int op, int a, int b) {
        return switch (op) {
            case 0x50 -> a < b ? 1 : 0;
            case 0x51 -> a <= b ? 1 : 0;
            case 0x52 -> a > b ? 1 : 0;
            case 0x53 -> a >= b ? 1 : 0;
            case 0x54 -> a == b ? 1 : 0;
            case 0x55 -> a != b ? 1 : 0;
            case 0x5a -> a != 0 && b != 0 ? 1 : 0;
            case 0x5b -> a != 0 || b != 0 ? 1 : 0;
            case 0x60 -> a + b;
            case 0x61 -> a - b;
            case 0x62 -> {
                check(b != 0);
                yield div26Dot6(a, b);
            }
            case 0x63 -> mul26Dot6(a, b);
            case 0x8b -> Math.max(a, b);
            case 0x8c -> Math.min(a, b);
            default -> throw INVALID;
        };
    }

    /// Executes a scalar or control-flow operation, honoring instruction definitions.
    static void execute(TrueTypeEngine e, int op) {
        switch (op) {
            case 0x1b -> e.branch(false);
            case 0x1c -> e.jump(e.pop());
            case 0x2a, 0x2b -> {
                if (op == 0x2b && e.top == 0) throw MISSING_CALL;
                int id = checked(e.pop(), e.functions.length);
                e.call(e.functions[id], op == 0x2a ? e.pop() : 1);
            }
            case 0x2c, 0x89 -> e.define(op == 0x89);
            case 0x2d -> throw INVALID;
            case 0x4b, 0x4c -> e.push(e.ppem);
            case 0x4f, 0x7e, 0x7f -> e.pop();
            case 0x50, 0x51, 0x52, 0x53, 0x54, 0x55, 0x5a, 0x5b, 0x60, 0x61, 0x62, 0x63, 0x8b, 0x8c -> {
                int b = e.pop();
                e.push(binary(op, e.pop(), b));
            }
            case 0x56, 0x57 -> e.push(((e.g.round(e.pop()) >> 6) & 1) ^ (op & 1));
            case 0x58 -> {
                if (e.pop() == 0) e.branch(true);
            }
            case 0x59 -> { }
            case 0x5c -> e.push(e.pop() == 0 ? 1 : 0);
            case 0x64 -> e.push(Math.abs(e.pop()));
            case 0x65 -> e.push(-e.pop());
            case 0x66 -> e.push(e.pop() & ~63);
            case 0x67 -> e.push((e.pop() + 63) & ~63);
            case 0x68, 0x69, 0x6a, 0x6b -> e.push(e.g.round(e.pop()));
            case 0x6c, 0x6d, 0x6e, 0x6f -> check(e.top > 0);
            case 0x78, 0x79 -> {
                boolean condition = e.pop() != 0;
                int offset = e.pop();
                if (condition == (op == 0x78)) e.jump(offset);
            }
            case 0x88 -> e.push(info(e, e.pop()));
            case 0x91, 0x92 -> {
                if (e.axes == 0) e.call(e.instructions[op], 1);
                else if (op == 0x92) e.push(17);
                else {
                    e.charge(e.axes);
                    for (int i = 0; i < e.axes; i++) e.push(e.coords.coordF2Dot14(i));
                }
            }
            default -> e.call(e.instructions[op], 1);
        }
    }
}
