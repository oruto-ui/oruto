package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.MeshGradient;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link MeshGradient} rasterizes smoothly across corners and respects rounded clips on {@link CPURenderer}.
@NotNullByDefault
final class MeshGradientCPURenderTest {
    /// Renders a 3x3 mesh gradient clipped to a rounded rectangle into an RGBA buffer.
    @Test void rendersSmoothClippedMeshGradient() {
        var colors = List.of(
                Color.srgb(1f, 0f, 0f), Color.srgb(1f, 0.5f, 0f), Color.srgb(1f, 1f, 0f),
                Color.srgb(0f, 1f, 0f), Color.srgb(0f, 0.8f, 0.8f), Color.srgb(0f, 0.5f, 1f),
                Color.srgb(0f, 0f, 1f), Color.srgb(0.6f, 0f, 1f), Color.srgb(1f, 0f, 0.6f));
        var gradient = MeshGradient.uniform(3, 3, colors);
        var dl = DisplayList.record(c -> c.withClip(
                RoundedRect.of(0, 0, 64, 64, 16f),
                clip -> clip.drawMeshGradient(gradient, new Rect(0, 0, 64, 64))));

        byte[] buf = new byte[64 * 64 * 4];
        var renderer = new CPURenderer(1);
        renderer.renderDisplayList(dl, Color.TRANSPARENT, 1f,
                CPURenderTarget.of(MemorySegment.ofArray(buf), 64, 64, 64 * 4,
                        ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB),
                SceneRenderResources.EMPTY);

        // Outer corner (0,0) is clipped out -> transparent.
        assertEquals(0, buf[3] & 0xFF);
        // Center pixel (32,32) is opaque and cyan-tinted.
        int center = (32 * 64 + 32) * 4;
        assertEquals(255, buf[center + 3] & 0xFF);
        assertTrue((buf[center + 1] & 0xFF) > 150, "Center green channel should be bright");
        assertTrue((buf[center + 2] & 0xFF) > 150, "Center blue channel should be bright");
    }
}
