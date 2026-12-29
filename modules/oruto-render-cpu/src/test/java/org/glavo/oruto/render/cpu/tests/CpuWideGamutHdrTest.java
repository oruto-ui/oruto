package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CpuRenderTarget;
import org.glavo.oruto.render.cpu.CpuRenderer;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests wide-gamut Display P3 round-tripping, HDR RGBA16_FLOAT rendering, PQ/FP16 sampling, and bypass policy.
@NotNullByDefault
final class CpuWideGamutHdrTest {
    /// Little-endian binary16 layout.
    private static final ValueLayout.OfShort HALF_LE = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    /// Saturated Display P3 red survives intact on a Display P3 render target.
    @Test
    void displayP3RoundTrip() {
        byte[] buf = new byte[4 * 4 * 4];
        var target = CpuRenderTarget.of(MemorySegment.ofArray(buf), 4, 4, 16,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.DISPLAY_P3);
        var scene = Scene.of(1, new Size(4, 4), 1f,
                Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f),
                new DisplayListNode(1, Point.ZERO, DisplayList.EMPTY));
        new CpuRenderer(1).render(scene, target);
        assertEquals(255, buf[0] & 0xff);
        assertTrue((buf[1] & 0xff) <= 1);
        assertTrue((buf[2] & 0xff) <= 1);
        assertEquals(255, buf[3] & 0xff);
    }

    /// Extended-linear HDR highlights preserve at high headroom and roll off under BT.2408 at SDR headroom.
    @Test
    void hdrHeadroomAndSdrIdentity() {
        var renderer = new CpuRenderer(1);
        byte[] buf = new byte[4 * 1 * 8];
        var dl = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 2, 1),
                    Brush.solid(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 0.5f, 0.5f, 0.5f, 1f)));
            c.fillRect(new Rect(2, 0, 2, 1),
                    Brush.solid(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 3.0f, 3.0f, 3.0f, 1f)));
        });
        var scene = Scene.of(1, new Size(4, 1), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, dl));
        var seg = MemorySegment.ofArray(buf);
        var target = CpuRenderTarget.of(seg, 4, 1, 32,
                ScenePixelFormat.RGBA16_FLOAT, SceneAlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB);

        renderer.configureColor(4.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED);
        renderer.render(scene, target);
        assertEquals(0.5f, Float.float16ToFloat(seg.get(HALF_LE, 0)), 1e-3f);
        assertEquals(3.0f, Float.float16ToFloat(seg.get(HALF_LE, 16)), 1e-2f);

        renderer.configureColor(1.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED);
        renderer.render(scene, target);
        assertEquals(0.5f, Float.float16ToFloat(seg.get(HALF_LE, 0)), 1e-3f);
        assertEquals(1.0f, Float.float16ToFloat(seg.get(HALF_LE, 16)), 1e-3f);

        renderer.configureColor(1.0f, ToneMappingMode.BT2408, ColorManagementPolicy.EXACT_BYPASS);
        renderer.render(scene, target);
        assertEquals(3.0f, Float.float16ToFloat(seg.get(HALF_LE, 16)), 1e-2f);
    }

    /// Samples both RGBA16_FLOAT extended-linear and 8-bit REC2100_PQ source images faithfully.
    @Test
    void samplesFloat16AndPqImages() {
        var fp16Id = new ImageResourceId(1);
        var pqId = new ImageResourceId(2);
        byte[] fp16Bytes = new byte[8];
        var fp16Seg = MemorySegment.ofArray(fp16Bytes);
        fp16Seg.set(HALF_LE, 0, Float.floatToFloat16(2.5f));
        fp16Seg.set(HALF_LE, 2, Float.floatToFloat16(0.5f));
        fp16Seg.set(HALF_LE, 4, Float.floatToFloat16(0.25f));
        fp16Seg.set(HALF_LE, 6, Float.floatToFloat16(1.0f));
        var fp16View = new SceneImageView(fp16Seg, 1, 1, 8,
                ScenePixelFormat.RGBA16_FLOAT, SceneAlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB);

        int pqCode = Math.round(Color.nitsToPq(Color.REFERENCE_SDR_WHITE_NITS) * 255f);
        var pqView = new SceneImageView(MemorySegment.ofArray(new byte[]{(byte) pqCode, (byte) pqCode, (byte) pqCode, (byte) 255}),
                1, 1, 4, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.REC2100_PQ);

        var resources = new SceneRenderResources(id -> id.equals(fp16Id) ? fp16View : id.equals(pqId) ? pqView : null,
                SceneRenderResources.EMPTY.glyphs());
        var dl = DisplayList.record(c -> {
            c.drawImage(fp16Id, new Rect(0, 0, 1, 1), null, ImageSampling.NEAREST, 1f);
            c.drawImage(pqId, new Rect(1, 0, 1, 1), null, ImageSampling.NEAREST, 1f);
        });
        var scene = Scene.of(1, new Size(2, 1), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, dl));
        var outSeg = MemorySegment.ofArray(new byte[16]);
        var target = CpuRenderTarget.of(outSeg, 2, 1, 16,
                ScenePixelFormat.RGBA16_FLOAT, SceneAlphaMode.OPAQUE, ColorSpace.EXTENDED_LINEAR_SRGB);

        var renderer = new CpuRenderer(1);
        renderer.configureColor(4.0f, ToneMappingMode.BT2408, ColorManagementPolicy.MANAGED);
        renderer.render(scene, target, resources);
        assertEquals(2.5f, Float.float16ToFloat(outSeg.get(HALF_LE, 0)), 1e-2f);
        assertEquals(0.5f, Float.float16ToFloat(outSeg.get(HALF_LE, 2)), 1e-2f);
        assertEquals(1.0f, Float.float16ToFloat(outSeg.get(HALF_LE, 8)), 0.05f);
    }
}
