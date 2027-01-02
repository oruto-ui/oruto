package org.glavo.oruto.shader.ir;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Structured statement with lexical scope.
@NotNullByDefault
public sealed interface Stmt {

    /// Mutable local declaration.
    @NotNullByDefault
    record VarDecl(String name, ShaderType type, @Nullable Expr init) implements Stmt {}

    /// Writes all or selected lanes of a local.
    @NotNullByDefault
    record Assign(String targetName, @Nullable String swizzle, Expr value) implements Stmt {}

    /// Writes an entry result.
    @NotNullByDefault
    record StageOutputWrite(StageOutput output, Expr value) implements Stmt {}

    /// Structured selection.
    @NotNullByDefault
    record If(Expr condition, @Unmodifiable List<Stmt> thenBody, @Unmodifiable List<Stmt> elseBody) implements Stmt {
        /// Freezes child order.
        public If {
            thenBody = List.copyOf(thenBody);
            elseBody = List.copyOf(elseBody);
        }
    }

    /// Counted integer iteration with exclusive upper bound.
    @NotNullByDefault
    record ForRange(String loopVar, int startInclusive, int endExclusive, @Unmodifiable List<Stmt> body) implements Stmt {
        /// Freezes child order.
        public ForRange {
            body = List.copyOf(body);
        }
    }

    /// Writes one element to a writable structured storage buffer.
    @NotNullByDefault
    record StorageBufferStore(StorageBufferBinding buffer, Expr index, Expr value) implements Stmt {}

    /// Writes one texel to a writable two-dimensional storage texture.
    @NotNullByDefault
    record StorageTextureStore(StorageTextureBinding texture, Expr coord, Expr value) implements Stmt {}

    /// Synchronizes workgroup memory accesses and execution across invocations in the same workgroup.
    @NotNullByDefault
    record WorkgroupBarrier() implements Stmt {}

    /// Terminates the current fragment.
    @NotNullByDefault
    record Discard() implements Stmt {}

    /// Returns from the current function.
    @NotNullByDefault
    record Return(@Nullable Expr value) implements Stmt {}
}
