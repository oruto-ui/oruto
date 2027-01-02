package org.glavo.oruto.shader.ui;

import org.glavo.oruto.shader.ir.*;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.shader.ir.ShaderType.*;

/// Short constructors for the typed expressions shared across UI pipelines.
@NotNullByDefault
final class UIExpressions {
    /// Static expression constructors only.
    private UIExpressions() {}

    /// Single precision literal.
    static Expr f(float n) { return new Expr.FloatLit(n); }

    /// Unsigned word literal.
    static Expr u(int n) { return new Expr.UintLit(n); }

    /// Extracts one or more lanes.
    static Expr sw(Expr v, String mask) { return new Expr.Swizzle(v, mask); }

    /// Component-wise choice.
    static Expr choose(Expr c, Expr a, Expr b) { return new Expr.Select(c, a, b); }

    /// Numeric conversion.
    static Expr cast(ShaderType type, Expr v) { return new Expr.Cast(type, v); }

    /// Arithmetic negation.
    static Expr neg(Expr v) { return new Expr.Unary(UnaryOp.NEG, v); }

    /// Tests whether any masked bit is set.
    static Expr has(Expr flags, int mask) { return ne(bits(flags, u(mask)), u(0)); }

    /// Assigns a complete local.
    static Stmt set(Expr.VarRef v, Expr value) { return new Stmt.Assign(v.name(), null, value); }

    /// Conditional statement with no alternative.
    static Stmt when(Expr condition, Stmt... body) { return new Stmt.If(condition, List.of(body), List.of()); }

    /// Ends a helper function.
    static Stmt ret(Expr value) { return new Stmt.Return(value); }

    /// Reads the x lanes.
    static Expr x(Expr value) { return sw(value, "x"); }

    /// Reads the y lanes.
    static Expr y(Expr value) { return sw(value, "y"); }

    /// Reads the z lanes.
    static Expr z(Expr value) { return sw(value, "z"); }

    /// Reads the w lanes.
    static Expr w(Expr value) { return sw(value, "w"); }

    /// Reads the xy lanes.
    static Expr xy(Expr value) { return sw(value, "xy"); }

    /// Reads the zw lanes.
    static Expr zw(Expr value) { return sw(value, "zw"); }

    /// Reads the rgb lanes.
    static Expr rgb(Expr value) { return sw(value, "rgb"); }

    /// Reads the a lanes.
    static Expr a(Expr value) { return sw(value, "a"); }

    /// Constructs a vec2.
    static Expr v2(Expr... args) { return new Expr.Construct(VEC2, List.of(args)); }

    /// Constructs a vec3.
    static Expr v3(Expr... args) { return new Expr.Construct(VEC3, List.of(args)); }

    /// Constructs a vec4.
    static Expr v4(Expr... args) { return new Expr.Construct(VEC4, List.of(args)); }

    /// Constructs a ivec2.
    static Expr i2(Expr... args) { return new Expr.Construct(IVEC2, List.of(args)); }

    /// Component-wise add operation.
    static Expr add(Expr a, Expr b) { return new Expr.Binary(BinaryOp.ADD, a, b); }

    /// Component-wise sub operation.
    static Expr sub(Expr a, Expr b) { return new Expr.Binary(BinaryOp.SUB, a, b); }

    /// Component-wise mul operation.
    static Expr mul(Expr a, Expr b) { return new Expr.Binary(BinaryOp.MUL, a, b); }

    /// Component-wise div operation.
    static Expr div(Expr a, Expr b) { return new Expr.Binary(BinaryOp.DIV, a, b); }

    /// Component-wise mod operation.
    static Expr mod(Expr a, Expr b) { return new Expr.Binary(BinaryOp.MOD, a, b); }

    /// Component-wise bit and operation.
    static Expr bits(Expr a, Expr b) { return new Expr.Binary(BinaryOp.BIT_AND, a, b); }

    /// Component-wise shr operation.
    static Expr shr(Expr a, Expr b) { return new Expr.Binary(BinaryOp.SHR, a, b); }

    /// Component-wise lt operation.
    static Expr lt(Expr a, Expr b) { return new Expr.Binary(BinaryOp.LT, a, b); }

    /// Component-wise ge operation.
    static Expr ge(Expr a, Expr b) { return new Expr.Binary(BinaryOp.GE, a, b); }

    /// Component-wise le operation.
    static Expr le(Expr a, Expr b) { return new Expr.Binary(BinaryOp.LE, a, b); }

    /// Component-wise and operation.
    static Expr and(Expr a, Expr b) { return new Expr.Binary(BinaryOp.AND, a, b); }

    /// Component-wise or operation.
    static Expr or(Expr a, Expr b) { return new Expr.Binary(BinaryOp.OR, a, b); }

    /// Component-wise eq operation.
    static Expr eq(Expr a, Expr b) { return new Expr.Binary(BinaryOp.EQ, a, b); }

    /// Component-wise ne operation.
    static Expr ne(Expr a, Expr b) { return new Expr.Binary(BinaryOp.NE, a, b); }

    /// Shader abs intrinsic.
    static Expr abs(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.ABS, List.of(a));
    }

    /// Shader min intrinsic.
    static Expr min(Expr a, Expr b) {
        return new Expr.IntrinsicCall(Intrinsic.MIN, List.of(a, b));
    }

    /// Shader max intrinsic.
    static Expr max(Expr a, Expr b) {
        return new Expr.IntrinsicCall(Intrinsic.MAX, List.of(a, b));
    }

    /// Shader clamp intrinsic.
    static Expr clamp(Expr a, Expr b, Expr c) {
        return new Expr.IntrinsicCall(Intrinsic.CLAMP, List.of(a, b, c));
    }

    /// Shader saturate intrinsic.
    static Expr saturate(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.SATURATE, List.of(a));
    }

    /// Shader mix intrinsic.
    static Expr mix(Expr a, Expr b, Expr c) {
        return new Expr.IntrinsicCall(Intrinsic.MIX, List.of(a, b, c));
    }

    /// Shader step intrinsic.
    static Expr step(Expr a, Expr b) {
        return new Expr.IntrinsicCall(Intrinsic.STEP, List.of(a, b));
    }

    /// Shader floor intrinsic.
    static Expr floor(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.FLOOR, List.of(a));
    }

    /// Shader ceil intrinsic.
    static Expr ceil(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.CEIL, List.of(a));
    }

    /// Shader fract intrinsic.
    static Expr fract(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.FRACT, List.of(a));
    }

    /// Shader sqrt intrinsic.
    static Expr sqrt(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.SQRT, List.of(a));
    }

    /// Shader pow intrinsic.
    static Expr pow(Expr a, Expr b) {
        return new Expr.IntrinsicCall(Intrinsic.POW, List.of(a, b));
    }

    /// Shader dot intrinsic.
    static Expr dot(Expr a, Expr b) {
        return new Expr.IntrinsicCall(Intrinsic.DOT, List.of(a, b));
    }

    /// Shader length intrinsic.
    static Expr length(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.LENGTH, List.of(a));
    }

    /// Shader screen-space derivative magnitude intrinsic ({@code abs(dFdx(a)) + abs(dFdy(a))}).
    static Expr fwidth(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.FWIDTH, List.of(a));
    }

    /// Shader all intrinsic.
    static Expr all(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.ALL, List.of(a));
    }

    /// Shader any intrinsic.
    static Expr any(Expr a) {
        return new Expr.IntrinsicCall(Intrinsic.ANY, List.of(a));
    }
}
