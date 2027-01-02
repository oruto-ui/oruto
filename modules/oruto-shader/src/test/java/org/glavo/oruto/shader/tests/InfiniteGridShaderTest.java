package org.glavo.oruto.shader.tests;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.glavo.oruto.shader.bundle.ShaderBundleCodec;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.emit.DXBCEmitter;
import org.glavo.oruto.shader.emit.DXBCVerifier;
import org.glavo.oruto.shader.emit.SPIRVEmitter;
import org.glavo.oruto.shader.emit.SPIRVVerifier;
import org.glavo.oruto.shader.ir.Expr;
import org.glavo.oruto.shader.ir.Intrinsic;
import org.glavo.oruto.shader.ir.Parameter;
import org.glavo.oruto.shader.ir.ShaderBuiltIn;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ir.ShaderValidator;
import org.glavo.oruto.shader.ir.StageInput;
import org.glavo.oruto.shader.ir.StageOutput;
import org.glavo.oruto.shader.ir.Stmt;
import org.glavo.oruto.shader.ir.WorkgroupSize;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies Slice 219 {@code Intrinsic.FWIDTH}, {@code InfiniteGrid3D} shaders, and {@code FS_NORMALS}
/// across all 7 graphics shader targets.
@NotNullByDefault
final class InfiniteGridShaderTest {
    /// Verifies infinite grid uniform layout, compilation, derivative opcodes, and OSHD round-trip.
    @Test void compilesInfiniteGridAllSevenTargets() {
        var module = Oruto3DShaders.infiniteGridModule();
        ShaderValidator.validate(module);
        assertEquals(1, module.uniforms().size());
        var ubo = module.uniforms().getFirst();
        assertEquals(Oruto3DShaders.INFINITE_GRID_UNIFORM_SIZE_BYTES, ubo.sizeBytes());
        assertEquals(160, ubo.sizeBytes());
        assertEquals(Oruto3DShaders.INFINITE_GRID_OFFSET_VP, ubo.offsetBytes(0));
        assertEquals(Oruto3DShaders.INFINITE_GRID_OFFSET_CAMERA_AND_PLANE, ubo.offsetBytes(4));
        assertEquals(Oruto3DShaders.INFINITE_GRID_OFFSET_GRID_PARAMS, ubo.offsetBytes(5));
        assertEquals(Oruto3DShaders.INFINITE_GRID_OFFSET_MINOR_COLOR, ubo.offsetBytes(6));
        assertEquals(Oruto3DShaders.INFINITE_GRID_OFFSET_MAJOR_COLOR, ubo.offsetBytes(7));
        assertEquals(Oruto3DShaders.INFINITE_GRID_OFFSET_AXIS_X_COLOR, ubo.offsetBytes(8));
        assertEquals(Oruto3DShaders.INFINITE_GRID_OFFSET_AXIS_Z_COLOR, ubo.offsetBytes(9));

        var bundle = Oruto3DShaders.compileInfiniteGridBundle();
        var entries = List.of(Oruto3DShaders.VS_INFINITE_GRID, Oruto3DShaders.FS_INFINITE_GRID);
        assertEquals(entries.size(), bundle.entries().size());
        assertTrue(bundle.entries().keySet().containsAll(entries));

        var vsRefl = bundle.entries().get(Oruto3DShaders.VS_INFINITE_GRID);
        assertNotNull(vsRefl);
        assertEquals(ShaderStage.VERTEX, vsRefl.stage());
        assertEquals(1, vsRefl.vertexInputs().size());
        assertEquals(0, vsRefl.vertexInputs().getFirst().location());

        var fsRefl = bundle.entries().get(Oruto3DShaders.FS_INFINITE_GRID);
        assertNotNull(fsRefl);
        assertEquals(ShaderStage.FRAGMENT, fsRefl.stage());

        // Shared text targets emit fwidth(...).
        String hlsl = new String(bundle.payload(Oruto3DShaders.FS_INFINITE_GRID, ShaderTarget.HLSL_SM_5_0),
                StandardCharsets.UTF_8);
        assertTrue(hlsl.contains("vs_mesh3d_infinite_grid") && hlsl.contains("fs_mesh3d_infinite_grid"));
        assertTrue(hlsl.contains("fwidth("), hlsl);

        String msl = new String(bundle.payload(Oruto3DShaders.FS_INFINITE_GRID, ShaderTarget.MSL_2_1),
                StandardCharsets.UTF_8);
        assertTrue(msl.contains("vs_mesh3d_infinite_grid") && msl.contains("fs_mesh3d_infinite_grid"));
        assertTrue(msl.contains("fwidth("), msl);

        String wgsl = new String(bundle.payload(Oruto3DShaders.FS_INFINITE_GRID, ShaderTarget.WGSL),
                StandardCharsets.UTF_8);
        assertTrue(wgsl.contains("vs_mesh3d_infinite_grid") && wgsl.contains("fs_mesh3d_infinite_grid"));
        assertTrue(wgsl.contains("fwidth("), wgsl);

        for (String entry : entries) {
            ShaderStage stage = entry.startsWith("vs_") ? ShaderStage.VERTEX : ShaderStage.FRAGMENT;
            byte[] spirv = bundle.payload(entry, ShaderTarget.SPIRV_1_3);
            byte[] dxbc = bundle.payload(entry, ShaderTarget.DXBC_5_0);
            SPIRVVerifier.verifyEntry(spirv, entry, stage);
            DXBCVerifier.verifyEntry(dxbc, stage);

            String glsl = new String(bundle.payload(entry, ShaderTarget.GLSL_330), StandardCharsets.UTF_8);
            String essl = new String(bundle.payload(entry, ShaderTarget.ESSL_3_0), StandardCharsets.UTF_8);
            assertTrue(glsl.startsWith("#version 330 core\n"));
            assertTrue(essl.startsWith("#version 300 es\n"));
            if (stage == ShaderStage.VERTEX) {
                assertTrue(glsl.contains("_pos.z * 2.0 - _pos.w"));
                assertTrue(essl.contains("_pos.z * 2.0 - _pos.w"));
            } else {
                assertTrue(glsl.contains("fwidth("), glsl);
                assertTrue(essl.contains("fwidth("), essl);
                assertTrue(containsSpirvOpcode(spirv, 209), "Expected OpFwidth (209)");
                assertTrue(containsDxbcOpcode(dxbc, 0x7a), "Expected deriv_rtx_coarse (0x7a / 122)");
                assertTrue(containsDxbcOpcode(dxbc, 0x7c), "Expected deriv_rty_coarse (0x7c / 124)");
            }
        }

        // OSHD codec round-trip.
        byte[] encoded = ShaderBundleCodec.encode(bundle);
        var decoded = ShaderBundleCodec.decode(MemorySegment.ofArray(encoded));
        assertEquals(bundle.entries(), decoded.entries());
        assertArrayEquals(bundle.sourceDigestSha256(), decoded.sourceDigestSha256());
        for (String entry : entries) {
            assertArrayEquals(bundle.payload(entry, ShaderTarget.SPIRV_1_3),
                    decoded.payload(entry, ShaderTarget.SPIRV_1_3));
            assertArrayEquals(bundle.payload(entry, ShaderTarget.DXBC_5_0),
                    decoded.payload(entry, ShaderTarget.DXBC_5_0));
        }
    }

    /// Verifies {@code FS_NORMALS} matches {@code VS_PBR}/{@code VS_PBR_INSTANCED} outputs 1:1 and compiles across all 7 targets.
    @Test void fsNormalsMatchesPBRVaryingsAndCompilesAllTargets() {
        var pbrModule = Oruto3DShaders.pbrModule();
        var vsPbr = findFunction(pbrModule, Oruto3DShaders.VS_PBR);
        var vsPbrInst = findFunction(pbrModule, Oruto3DShaders.VS_PBR_INSTANCED);
        var fsNormals = findFunction(pbrModule, Oruto3DShaders.FS_NORMALS);

        var vsOuts = vsPbr.outputs().stream().filter(o -> o.builtIn() == null).toList();
        var vsInstOuts = vsPbrInst.outputs().stream().filter(o -> o.builtIn() == null).toList();
        var fsIns = fsNormals.inputs().stream().filter(i -> i.builtIn() == null).toList();
        assertEquals(vsOuts.size(), fsIns.size());
        assertEquals(vsInstOuts.size(), fsIns.size());
        for (int i = 0; i < fsIns.size(); i++) {
            assertEquals(vsOuts.get(i).location(), fsIns.get(i).location());
            assertEquals(vsOuts.get(i).type(), fsIns.get(i).type());
            assertEquals(vsOuts.get(i).semanticName(), fsIns.get(i).semanticName());
            assertEquals(vsOuts.get(i).semanticIndex(), fsIns.get(i).semanticIndex());
            assertEquals(vsInstOuts.get(i).location(), fsIns.get(i).location());
            assertEquals(vsInstOuts.get(i).type(), fsIns.get(i).type());
        }

        var bundle = Oruto3DShaders.compilePBRBundle();
        assertTrue(bundle.entries().containsKey(Oruto3DShaders.FS_NORMALS));
        byte[] spirv = bundle.payload(Oruto3DShaders.FS_NORMALS, ShaderTarget.SPIRV_1_3);
        byte[] dxbc = bundle.payload(Oruto3DShaders.FS_NORMALS, ShaderTarget.DXBC_5_0);
        SPIRVVerifier.verifyEntry(spirv, Oruto3DShaders.FS_NORMALS, ShaderStage.FRAGMENT);
        DXBCVerifier.verifyEntry(dxbc, ShaderStage.FRAGMENT);
        for (var target : List.of(ShaderTarget.HLSL_SM_5_0, ShaderTarget.MSL_2_1, ShaderTarget.WGSL,
                ShaderTarget.GLSL_330, ShaderTarget.ESSL_3_0)) {
            String src = new String(bundle.payload(Oruto3DShaders.FS_NORMALS, target), StandardCharsets.UTF_8);
            assertTrue(src.contains(Oruto3DShaders.FS_NORMALS) || target == ShaderTarget.GLSL_330
                    || target == ShaderTarget.ESSL_3_0, "Missing entry in " + target);
            assertFalse(src.isBlank());
        }
    }

    /// Verifies {@code Intrinsic.FWIDTH} type rules and fragment-stage restriction.
    @Test void fwidthValidationAndAllVectorWidths() {
        var fragCoord = new StageInput("pos", VEC4, ShaderBuiltIn.FRAG_COORD, 0, "SV_Position", 0, false, false);
        var fragOut = new StageOutput("color", VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        var vOut = new StageOutput("clip", VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false);

        // Valid float scalar and vector widths in FRAGMENT stage via helper.
        var helper = new ShaderFunction("fwHelper", null, List.of(new Parameter("p", VEC4)), FLOAT,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("s", FLOAT, fwidth(new Expr.Swizzle(new Expr.VarRef("p", VEC4), "x"))),
                        new Stmt.VarDecl("v2", VEC2, fwidth(new Expr.Swizzle(new Expr.VarRef("p", VEC4), "xy"))),
                        new Stmt.VarDecl("v3", VEC3, fwidth(new Expr.Swizzle(new Expr.VarRef("p", VEC4), "xyz"))),
                        new Stmt.VarDecl("v4", VEC4, fwidth(new Expr.VarRef("p", VEC4))),
                        new Stmt.Return(new Expr.VarRef("s", FLOAT))));
        var fs = new ShaderFunction("fs", ShaderStage.FRAGMENT, List.of(), null,
                List.of(fragCoord), List.of(fragOut), List.of(
                        new Stmt.VarDecl("w", FLOAT, new Expr.Call("fwHelper", FLOAT, List.of(new Expr.StageInputRef(fragCoord)))),
                        new Stmt.StageOutputWrite(fragOut, new Expr.Construct(VEC4, List.of(new Expr.VarRef("w", FLOAT))))));
        var validModule = ShaderModule.builder("ValidFwidth").function(helper).function(fs).build();
        ShaderValidator.validate(validModule);
        SPIRVVerifier.verifyEntry(SPIRVEmitter.emit(validModule, "fs"), "fs", ShaderStage.FRAGMENT);
        DXBCVerifier.verifyEntry(DXBCEmitter.emit(validModule, "fs"), ShaderStage.FRAGMENT);

        // Rejected directly in VERTEX stage.
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("VertFwidth")
                .function(new ShaderFunction("vs", ShaderStage.VERTEX, List.of(), null,
                        List.of(), List.of(vOut), List.of(
                                new Stmt.StageOutputWrite(vOut, new Expr.Construct(VEC4, List.of(fwidth(new Expr.FloatLit(1f))))))))
                .build());

        // Rejected transitively in VERTEX stage via helper.
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("VertHelperFwidth")
                .function(helper)
                .function(new ShaderFunction("vs", ShaderStage.VERTEX, List.of(), null,
                        List.of(), List.of(vOut), List.of(
                                new Stmt.VarDecl("w", FLOAT, new Expr.Call("fwHelper", FLOAT,
                                        List.of(new Expr.Construct(VEC4, List.of(new Expr.FloatLit(1f)))))),
                                new Stmt.StageOutputWrite(vOut, new Expr.Construct(VEC4, List.of(new Expr.VarRef("w", FLOAT)))))))
                .build());

        // Rejected in COMPUTE stage.
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("CompFwidth")
                .function(new ShaderFunction("cs", ShaderStage.COMPUTE, List.of(), null,
                        List.of(), List.of(), List.of(
                                new Stmt.VarDecl("w", FLOAT, fwidth(new Expr.FloatLit(1f)))),
                        new WorkgroupSize(1, 1, 1)))
                .build());

        // Rejected for non-float and matrix arguments.
        for (var badArg : List.<Expr>of(
                new Expr.IntLit(1),
                new Expr.UintLit(1),
                new Expr.BoolLit(true),
                new Expr.Construct(ShaderType.MAT2, List.of(new Expr.FloatLit(1f))),
                new Expr.Construct(ShaderType.MAT4, List.of(new Expr.FloatLit(1f))))) {
            assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("BadFwidthType")
                    .function(new ShaderFunction("fs", ShaderStage.FRAGMENT, List.of(), null,
                            List.of(), List.of(fragOut), List.of(
                                    new Stmt.VarDecl("bad", badArg.type(), fwidth(badArg)),
                                    new Stmt.StageOutputWrite(fragOut, new Expr.Construct(VEC4, List.of(new Expr.FloatLit(0f)))))))
                    .build());
        }

        // Rejected for wrong arity (0 or 2).
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("BadFwidthArity2")
                .function(new ShaderFunction("fs", ShaderStage.FRAGMENT, List.of(), null,
                        List.of(), List.of(fragOut), List.of(
                                new Stmt.StageOutputWrite(fragOut, new Expr.Construct(VEC4, List.of(
                                        new Expr.IntrinsicCall(Intrinsic.FWIDTH,
                                                List.of(new Expr.FloatLit(1f), new Expr.FloatLit(2f)))))))))
                .build());
    }

    /// Shorthand for {@code Intrinsic.FWIDTH}.
    private static Expr fwidth(Expr arg) {
        return new Expr.IntrinsicCall(Intrinsic.FWIDTH, List.of(arg));
    }

    /// Finds a named function inside a shader module.
    private static ShaderFunction findFunction(ShaderModule module, String name) {
        return module.functions().stream()
                .filter(f -> f.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing function: " + name));
    }

    /// Scans a SPIR-V word stream for an opcode.
    private static boolean containsSpirvOpcode(byte[] spirv, int opcode) {
        var ints = ByteBuffer.wrap(spirv).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int pos = 5;
        while (pos < ints.limit()) {
            int word = ints.get(pos);
            if ((word & 0xffff) == opcode) return true;
            pos += word >>> 16;
        }
        return false;
    }

    /// Scans a DXBC container SHEX chunk for a specific SM 5.0 opcode.
    private static boolean containsDxbcOpcode(byte[] dxbc, int opcode) {
        var buf = ByteBuffer.wrap(dxbc).order(ByteOrder.LITTLE_ENDIAN);
        int chunks = buf.getInt(28);
        for (int c = 0; c < chunks; c++) {
            int off = buf.getInt(32 + c * 4);
            if (buf.getInt(off) != 0x58454853) continue; // SHEX
            int words = buf.getInt(off + 4) / 4;
            int i = 2;
            while (i < words) {
                int token = buf.getInt(off + 8 + i * 4);
                if ((token & 0x7ff) == opcode) return true;
                i += (token >>> 24) & 0x7f;
            }
        }
        return false;
    }
}
