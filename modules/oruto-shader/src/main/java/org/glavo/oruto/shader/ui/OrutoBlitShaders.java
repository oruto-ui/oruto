package org.glavo.oruto.shader.ui;

import java.util.List;
import org.glavo.oruto.shader.emit.DXBCEmitter;
import org.glavo.oruto.shader.emit.GLSLEmitter;
import org.glavo.oruto.shader.emit.GLSLProfile;
import org.glavo.oruto.shader.ir.BinaryOp;
import org.glavo.oruto.shader.ir.Expr;
import org.glavo.oruto.shader.ir.Expr.Binary;
import org.glavo.oruto.shader.ir.Expr.Call;
import org.glavo.oruto.shader.ir.Expr.Cast;
import org.glavo.oruto.shader.ir.Expr.Construct;
import org.glavo.oruto.shader.ir.Expr.FloatLit;
import org.glavo.oruto.shader.ir.Expr.IntrinsicCall;
import org.glavo.oruto.shader.ir.Expr.StageInputRef;
import org.glavo.oruto.shader.ir.Expr.Swizzle;
import org.glavo.oruto.shader.ir.Expr.TexSampleLod;
import org.glavo.oruto.shader.ir.Expr.VarRef;
import org.glavo.oruto.shader.ir.Intrinsic;
import org.glavo.oruto.shader.ir.Parameter;
import org.glavo.oruto.shader.ir.SamplerBinding;
import org.glavo.oruto.shader.ir.ShaderBuiltIn;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ir.StageInput;
import org.glavo.oruto.shader.ir.StageOutput;
import org.glavo.oruto.shader.ir.Stmt.Return;
import org.glavo.oruto.shader.ir.Stmt.StageOutputWrite;
import org.glavo.oruto.shader.ir.Stmt.VarDecl;
import org.glavo.oruto.shader.ir.TextureBinding;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure-Java shader IR definition for fullscreen linear-to-sRGB framebuffer presentation blits.
@NotNullByDefault
public final class OrutoBlitShaders {
    /// Source texture sampled by the fullscreen blit fragment shader.
    private static final TextureBinding SRC_TEX = new TextureBinding("srcTex", 0, 0, 0, ShaderType.FLOAT);
    /// Linear/nearest sampler paired with {@link #SRC_TEX}.
    private static final SamplerBinding SRC_SAMPLER = new SamplerBinding("srcSampler", 0, 1, 0);

    /// Utility shader factory only.
    private OrutoBlitShaders() {}

    /// Lazy validated IR module holder.
    @NotNullByDefault
    private static final class Source {
        /// Validated shader module containing the fullscreen blit stages and sRGB helper.
        static final ShaderModule MODULE = build();
    }

    /// Returns the validated fullscreen blit shader module.
    public static ShaderModule module() {
        return Source.MODULE;
    }

    /// Standalone Direct3D 11 SM 5.0 blit stage.
    public static byte[] dxbcBytes(String entryName) {
        return DXBCEmitter.emit(module(), entryName);
    }

    /// Emits GLSL/ESSL source for {@code entryName} under {@code profile}.
    public static String glslSource(String entryName, GLSLProfile profile) {
        return GLSLEmitter.emit(module(), entryName, profile);
    }

    /// Emits the OpenGL ES 3.0 vertex shader flipping top-left FBO rows.
    public static String essl300BlitVertex() {
        return glslSource("vs_blit", GLSLProfile.ESSL_300);
    }

    /// Emits the OpenGL ES 3.0 linear-to-sRGB fragment shader.
    public static String essl300BlitFragment() {
        return glslSource("fs_blit", GLSLProfile.ESSL_300);
    }

    /// Constructs and validates the single-source fullscreen blit module.
    private static ShaderModule build() {
        var vertexId = new StageInput("vertexId", ShaderType.UINT, ShaderBuiltIn.VERTEX_INDEX, 0, "SV_VertexID", 0, false, false);
        var vUvOut = new StageOutput("v_uv", ShaderType.VEC2, null, 0, "TEXCOORD", 0, false, false);
        var posOut = new StageOutput("position", ShaderType.VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false);

        // p = vec2(float((vertexId << 1u) & 2u), float(vertexId & 2u))
        Expr vid = new StageInputRef(vertexId);
        Expr two = new Expr.UintLit(2);
        Expr px = new Cast(ShaderType.FLOAT, new Binary(BinaryOp.BIT_AND,
                new Binary(BinaryOp.SHL, vid, new Expr.UintLit(1)), two));
        Expr py = new Cast(ShaderType.FLOAT, new Binary(BinaryOp.BIT_AND, vid, two));
        var pVar = new VarRef("p", ShaderType.VEC2);
        var vs = new ShaderFunction(
                "vs_blit",
                ShaderStage.VERTEX,
                List.of(),
                null,
                List.of(vertexId),
                List.of(vUvOut, posOut),
                List.of(
                        new VarDecl("p", ShaderType.VEC2, new Construct(ShaderType.VEC2, List.of(px, py))),
                        new StageOutputWrite(vUvOut, new Construct(ShaderType.VEC2, List.of(
                                new Swizzle(pVar, "x"),
                                new Binary(BinaryOp.SUB, new FloatLit(1.0f), new Swizzle(pVar, "y"))))),
                        new StageOutputWrite(posOut, new Construct(ShaderType.VEC4, List.of(
                                new Binary(BinaryOp.SUB, new Binary(BinaryOp.MUL, new Swizzle(pVar, "x"), new FloatLit(2.0f)), new FloatLit(1.0f)),
                                new Binary(BinaryOp.SUB, new Binary(BinaryOp.MUL, new Swizzle(pVar, "y"), new FloatLit(2.0f)), new FloatLit(1.0f)),
                                new FloatLit(0.0f),
                                new FloatLit(1.0f))))));

        // linearToSrgb(vec3 c)
        var cParam = new Parameter("c", ShaderType.VEC3);
        var cRef = new VarRef("c", ShaderType.VEC3);
        var loRef = new VarRef("lo", ShaderType.VEC3);
        var hiRef = new VarRef("hi", ShaderType.VEC3);
        Expr zero3 = new Construct(ShaderType.VEC3, List.of(new FloatLit(0f), new FloatLit(0f), new FloatLit(0f)));
        Expr exp3 = new Construct(ShaderType.VEC3, List.of(
                new FloatLit(1.0f / 2.4f), new FloatLit(1.0f / 2.4f), new FloatLit(1.0f / 2.4f)));
        Expr thresh3 = new Construct(ShaderType.VEC3, List.of(
                new FloatLit(0.0031308f), new FloatLit(0.0031308f), new FloatLit(0.0031308f)));
        var linearToSrgb = new ShaderFunction(
                "linearToSrgb",
                null,
                List.of(cParam),
                ShaderType.VEC3,
                List.of(),
                List.of(),
                List.of(
                        new VarDecl("lo", ShaderType.VEC3, new Binary(BinaryOp.MUL, cRef, new FloatLit(12.92f))),
                        new VarDecl("hi", ShaderType.VEC3, new Binary(BinaryOp.SUB,
                                new Binary(BinaryOp.MUL, new FloatLit(1.055f),
                                        new IntrinsicCall(Intrinsic.POW, List.of(
                                                new IntrinsicCall(Intrinsic.MAX, List.of(cRef, zero3)), exp3))),
                                new FloatLit(0.055f))),
                        new Return(new IntrinsicCall(Intrinsic.MIX, List.of(
                                loRef, hiRef, new IntrinsicCall(Intrinsic.STEP, List.of(thresh3, cRef)))))));

        var vUvIn = new StageInput("v_uv", ShaderType.VEC2, null, 0, "TEXCOORD", 0, false, false);
        var fragOut = new StageOutput("fragColor", ShaderType.VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        var sampleRef = new VarRef("sampled", ShaderType.VEC4);
        var fs = new ShaderFunction(
                "fs_blit",
                ShaderStage.FRAGMENT,
                List.of(),
                null,
                List.of(vUvIn),
                List.of(fragOut),
                List.of(
                        new VarDecl("sampled", ShaderType.VEC4,
                                new TexSampleLod(SRC_TEX, SRC_SAMPLER, new StageInputRef(vUvIn), new FloatLit(0f))),
                        new StageOutputWrite(fragOut, new Construct(ShaderType.VEC4, List.of(
                                new Call("linearToSrgb", ShaderType.VEC3, List.of(new Swizzle(sampleRef, "rgb"))),
                                new Swizzle(sampleRef, "a"))))));

        return ShaderModule.builder("OrutoBlit")
                .texture(SRC_TEX)
                .sampler(SRC_SAMPLER)
                .function(linearToSrgb)
                .function(vs)
                .function(fs)
                .build();
    }
}
