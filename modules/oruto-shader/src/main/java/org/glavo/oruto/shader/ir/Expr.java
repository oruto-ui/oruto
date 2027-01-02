package org.glavo.oruto.shader.ir;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Typed shader value without side effects.
@NotNullByDefault
public sealed interface Expr {
    /// Shape after scalar broadcast and lane selection.
    ShaderType type();

    /// Boolean constant.
    @NotNullByDefault
    record BoolLit(boolean value) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.BOOL;
        }
    }

    /// Signed integer constant.
    @NotNullByDefault
    record IntLit(int value) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.INT;
        }
    }

    /// Unsigned integer constant represented by its bits.
    @NotNullByDefault
    record UintLit(int value) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.UINT;
        }
    }

    /// IEEE single precision constant.
    @NotNullByDefault
    record FloatLit(float value) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.FLOAT;
        }
    }

    /// Typed local or parameter reference.
    @NotNullByDefault
    record VarRef(String name, ShaderType type) implements Expr {}

    /// Read from the entry interface.
    @NotNullByDefault
    record StageInputRef(StageInput input) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return input.type();
        }
    }

    /// Read from a bound uniform block.
    @NotNullByDefault
    record UniformFieldRef(UniformBlock block, UniformField field) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return field.type();
        }
    }

    /// Assembles lanes in order.
    @NotNullByDefault
    record Construct(ShaderType type, @Unmodifiable List<Expr> args) implements Expr {
        /// Freezes child order.
        public Construct {
            args = List.copyOf(args);
        }
    }

    /// Selects and reorders lanes.
    @NotNullByDefault
    record Swizzle(Expr value, String mask) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.vector(value.type().componentType(), mask.length());
        }
    }

    /// Numeric conversion.
    @NotNullByDefault
    record Cast(ShaderType type, Expr value) implements Expr {}

    /// Bit-preserving reinterpretation.
    @NotNullByDefault
    record Bitcast(ShaderType type, Expr value) implements Expr {}

    /// Component-wise unary operation.
    @NotNullByDefault
    record Unary(UnaryOp op, Expr value) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return value.type();
        }
    }

    /// Pairwise operation with scalar broadcast.
    @NotNullByDefault
    record Binary(BinaryOp op, Expr left, Expr right) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return switch (op) {
                case EQ, NE, LT, LE, GT, GE -> ShaderType.vector(ShaderType.BOOL,
                        Math.max(left.type().componentCount(), right.type().componentCount()));
                default -> left.type().isScalar() ? right.type() : left.type();
            };
        }
    }

    /// Conditional value selection.
    @NotNullByDefault
    record Select(Expr condition, Expr whenTrue, Expr whenFalse) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return whenTrue.type();
        }
    }

    /// Numeric built-in with implicit result shape.
    @NotNullByDefault
    record IntrinsicCall(Intrinsic op, @Unmodifiable List<Expr> args) implements Expr {
        /// Freezes child order.
        public IntrinsicCall {
            args = List.copyOf(args);
        }
        /// Result shape.
        @Override public ShaderType type() {
            return switch (op) {
                case DOT, LENGTH -> ShaderType.FLOAT;
                case ALL, ANY -> ShaderType.BOOL;
                default -> args.stream().map(Expr::type).filter(ShaderType::isVector).findFirst()
                        .orElseGet(() -> args.getFirst().type());
            };
        }
    }

    /// Fetches one base-level texel.
    @NotNullByDefault
    record TexLoad(TextureBinding texture, Expr coord) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.vector(texture.componentType(), 4);
        }
    }

    /// Base-level texture dimensions.
    @NotNullByDefault
    record TexDimensions(TextureBinding texture) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.UVEC2;
        }
    }

    /// Samples a texture at an explicit mip level.
    @NotNullByDefault
    record TexSampleLod(TextureBinding texture, SamplerBinding sampler, Expr uv, Expr lod) implements Expr {
        /// Result shape.
        @Override public ShaderType type() {
            return ShaderType.vector(texture.componentType(), 4);
        }
    }

    /// Samples a two-dimensional depth texture with hardware comparison at mip level zero.
    @NotNullByDefault
    record TexSampleCompare(TextureBinding texture, SamplerBinding sampler, Expr uv, Expr refDepth) implements Expr {
        /// Scalar comparison factor in the range {@code [0, 1]}.
        @Override public ShaderType type() {
            return ShaderType.FLOAT;
        }
    }

    /// Reads one element from a structured storage buffer.
    @NotNullByDefault
    record StorageBufferLoad(StorageBufferBinding buffer, Expr index) implements Expr {
        /// Result shape matches the buffer element type.
        @Override public ShaderType type() {
            return buffer.elementType();
        }
    }

    /// Invocation of a typed helper.
    @NotNullByDefault
    record Call(String functionName, ShaderType type, @Unmodifiable List<Expr> args) implements Expr {
        /// Freezes child order.
        public Call {
            args = List.copyOf(args);
        }
    }
}
