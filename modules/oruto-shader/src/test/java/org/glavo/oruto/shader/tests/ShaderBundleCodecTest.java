package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.bundle.*;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Portable bundle contract, independent of driver availability.
@NotNullByDefault
final class ShaderBundleCodecTest {
    /// Both decoder overloads preserve canonical order and isolate all mutable storage.
    @Test void roundTrip() {
        var bundle = OrutoUIShaders.compileBundle();
        var data = ShaderBundleCodec.encode(bundle);
        var header = ByteBuffer.wrap(data);
        assertEquals(0x4f534844, header.getInt());
        assertEquals(1, header.getShort());
        assertArrayEquals(ShaderBundle.sourceDigest(OrutoUIShaders.module()), Arrays.copyOfRange(data, 6, 38));
        var copy = ShaderBundleCodec.decode(MemorySegment.ofArray(data));
        assertEquals(bundle.bundleName(), copy.bundleName());
        assertEquals(bundle.entries(), copy.entries());
        assertEquals(22, copy.entries().size());
        assertArrayEquals(bundle.sourceDigestSha256(), copy.sourceDigestSha256());
        assertArrayEquals(data, ShaderBundleCodec.encode(copy));
        assertArrayEquals(data, ShaderBundleCodec.encode(ShaderBundle.compile(bundle.bundleName(), OrutoUIShaders.module())));
        Arrays.fill(data, (byte) 0);
        for (var e : copy.entries().values()) {
            assertEquals(32, e.uniformSizeBytes());
            assertEquals(List.of(new UniformFieldReflection("u", ShaderType.VEC4, 0, 16),
                    new UniformFieldReflection("viewportSize", ShaderType.VEC2, 16, 8),
                    new UniformFieldReflection("pad", ShaderType.VEC2, 24, 8)), e.uniforms());
            assertEquals(6, e.bindings().size());
            for (int i = 0; i < 6; i++) {
                assertEquals(0, e.bindings().get(i).set());
                assertEquals(i, e.bindings().get(i).binding());
            }
            assertEquals(e.stage() == ShaderStage.VERTEX ? 4 : 0, e.vertexInputs().size());
            for (int i = 0; i < e.vertexInputs().size(); i++) {
                assertEquals(new VertexAttributeReflection("LANE", i, i, ShaderType.VEC4, i * 16, true),
                        e.vertexInputs().get(i));
            }
            for (var target : List.of(ShaderTarget.HLSL_SM_5_0, ShaderTarget.SPIRV_1_3,
                    ShaderTarget.WGSL, ShaderTarget.MSL_2_1, ShaderTarget.DXBC_5_0)) {
                byte[] bytes = copy.payload(e.name(), target);
                assertArrayEquals(bundle.payload(e.name(), target), bytes);
                Arrays.fill(bytes, (byte) 0);
                assertArrayEquals(bundle.payload(e.name(), target), copy.payload(e.name(), target));
            }
        }
    }

    /// The appended binary tag preserves version-one ordinals and enforces checksum validation.
    @Test void dxbcPayload() {
        assertArrayEquals(new ShaderTarget[]{ShaderTarget.HLSL_SM_5_0, ShaderTarget.SPIRV_1_3,
                ShaderTarget.MSL_2_1, ShaderTarget.WGSL, ShaderTarget.ESSL_3_0, ShaderTarget.GLSL_330,
                ShaderTarget.DXBC_5_0, ShaderTarget.GLSL_430}, ShaderTarget.values());
        var bytes = ShaderBundleCodec.encode(OrutoUIShaders.compileBundle());
        var code = OrutoUIShaders.dxbcBytes("vs_sdf_box");
        assertArrayEquals(code, ShaderBundleCodec.decode(bytes).payload("vs_sdf_box", ShaderTarget.DXBC_5_0));
        int offset = 0;
        while (offset <= bytes.length - code.length
                && !Arrays.equals(bytes, offset, offset + code.length, code, 0, code.length)) offset++;
        assertTrue(offset <= bytes.length - code.length);
        bytes[offset + 4] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> ShaderBundleCodec.decode(bytes));
    }

    /// Framing errors are rejected before untrusted lengths can drive allocations.
    @Test void corruptData() {
        var bytes = ShaderBundleCodec.encode(OrutoUIShaders.compileBundle());
        for (int n : new int[]{0, 3, 5, 38, 50, bytes.length - 1, bytes.length + 1}) {
            assertThrows(IllegalArgumentException.class, () -> ShaderBundleCodec.decode(Arrays.copyOf(bytes, n)));
        }
        // Valid binary framing but a different entry in the reflection directory.
        byte[] changed = bytes.clone();
        changed[42 + ByteBuffer.wrap(bytes).getInt(38) + 8] = 'Z';
        assertThrows(IllegalArgumentException.class, () -> ShaderBundleCodec.decode(changed));
        for (int i : new int[]{0, 5, 38, 42}) {
            byte[] corrupt = bytes.clone();
            corrupt[i] = (byte) 255;
            assertThrows(IllegalArgumentException.class, () -> ShaderBundleCodec.decode(corrupt));
        }
    }
}
