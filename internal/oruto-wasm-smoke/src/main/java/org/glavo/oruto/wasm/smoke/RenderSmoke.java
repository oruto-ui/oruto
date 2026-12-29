package org.glavo.oruto.wasm.smoke;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CpuRenderTarget;
import org.glavo.oruto.render.cpu.CpuRenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.MemorySegment;

/// Checks that a signal update repaints every tile of a reusable heap target.
@NotNullByDefault
public final class RenderSmoke {
    /// No instances.
    private RenderSmoke() {}

    /// Prints the completion marker only after checking both RGBA frames.
    public static void main(String[] args) {
        var state = Signal.of(false);
        var pixels = new byte[64 * 64 * 4];
        var target = CpuRenderTarget.of(MemorySegment.ofArray(pixels), 64, 64, 64 * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        var renderer = new CpuRenderer(1);
        for (int frame = 0; frame < 2; frame++) {
            var color = state.get() ? Color.srgb(1, 0, 0) : Color.srgb(0, 0, 1);
            var list = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 64, 64), Brush.solid(color)));
            renderer.render(Scene.of(frame, new Size(64, 64), 1, Color.BLACK,
                    new DisplayListNode(1, Point.ZERO, list)), target);
            for (int i = 0; i < pixels.length; i += 4) {
                if ((pixels[i] & 255) != frame * 255 || pixels[i + 1] != 0
                        || (pixels[i + 2] & 255) != (1 - frame) * 255 || pixels[i + 3] != -1) {
                    throw new AssertionError("Unexpected pixel " + i / 4 + " in frame " + frame);
                }
            }
            state.set(true);
        }
        System.out.println("Oruto render smoke passed");
    }
}
