package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies MD3 `ToggleSwitch` visual state transitions, `Slider` gap/bubble rendering, and `RangeSlider` parts.
@NotNullByDefault
final class Material3SwitchAndSliderTest {
    /// Blank glyph resolver for font-independent pixel comparisons.
    private static final SceneRenderResources RESOURCES =
            new SceneRenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> false);

    /// Pressing an MD3 `ToggleSwitch` grows its thumb and checked/unchecked produce distinct pixels.
    @Test
    void toggleSwitchChangesPixelsAcrossStates() {
        var checked = Signal.ofBoolean(false);
        var sw = ToggleSwitchWidget.controlled("Power", checked, ignored -> {});
        try (var platform = HeadlessTestPlatform.create(new Size(160, 60), 1f, Color.WHITE)) {
            platform.mount(sw, Material3Theme.light().environment());
            byte[] offPixels = capture(platform);

            checked.set(true);
            platform.commit();
            byte[] onPixels = capture(platform);
            assertFalse(Arrays.equals(offPixels, onPixels));

            sw.setPseudoState(PseudoState.PRESSED, true);
            platform.commit();
            byte[] pressedPixels = capture(platform);
            assertFalse(Arrays.equals(onPixels, pressedPixels));
        }
    }

    /// Dragging an MD3 `ToggleSwitch` updates pixels live, previews `visualChecked()`, and springs back below 50%.
    @Test
    void toggleSwitchDragUpdatesPixelsAndSpringsBack() {
        var sw = ToggleSwitchWidget.of("Sync", false);
        try (var platform = HeadlessTestPlatform.create(new Size(160, 60), 1f, Color.WHITE)) {
            platform.mount(sw, Material3Theme.light().environment());
            byte[] rest = captureComposed(platform);
            var ui = platform.runtime();

            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    20f, 24f, 0, 0, 0, false, 1, 1, 0, platform.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            platform.commit();
            platform.advanceTime(Duration.ofMillis(16));
            // MD3 thumb travel is 20dp; +6dp = 30%.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    26f, 24f, 0, 0, 0, false, 0, 1, 0, platform.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            platform.commit();
            byte[] partial = captureComposed(platform);
            assertTrue(sw.isDragging());
            assertFalse(sw.visualChecked());
            assertFalse(Arrays.equals(rest, partial));

            // Crossing 50% (+12dp = 60%) flips visualChecked() live.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    32f, 24f, 0, 0, 0, false, 0, 1, 0, platform.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            platform.commit();
            byte[] crossed = captureComposed(platform);
            assertTrue(sw.visualChecked());
            assertFalse(Arrays.equals(partial, crossed));

            // Drag back to 30% and release: bounces back to unchecked.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    26f, 24f, 0, 0, 0, false, 0, 1, 0, platform.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.UP,
                    26f, 24f, 0, 0, 0, false, 1, 0, 0, platform.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            // Leave the root viewport so hover halo and engaged thumb tint clear before comparing against rest pixels.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.LEAVE,
                    -1f, -1f, 0, 0, 0, false, 0, 0, 0, platform.nowNanos(),
                    ui.surfaceGeneration(), ui.commitVersion()));
            platform.commit();
            assertFalse(sw.checked());
            // Step frame-by-frame so M3Ripple and M3SpringValue (which cap their first tick dt to ~16ms) fully settle.
            for (int i = 0; i < 40; i++) platform.advanceTime(Duration.ofMillis(16));
            platform.commit();
            assertEquals(0f, sw.thumbPosition(), 0.002f);
            assertArrayEquals(rest, captureComposed(platform));
        }
    }

    /// `RangeSlider` exposes independent `LOWER_THUMB`, `UPPER_THUMB`, and `TRACK` sub-parts and honors part styling.
    @Test
    void rangeSliderExposesPartsAndHonorsOverrides() {
        var slider = RangeSlider.of(0, 100, 1, 25, 75);
        slider.style(s -> s
                .part(RangeSlider.TRACK, p -> p.bg(Color.srgb(1, 0, 0)))
                .part(RangeSlider.INDICATOR, p -> p.bg(Color.srgb(0, 1, 0)))
                .part(RangeSlider.LOWER_THUMB, p -> p.bg(Color.srgb(0, 0, 1)))
                .part(RangeSlider.UPPER_THUMB, p -> p.bg(Color.srgb(1, 0, 1))));
        try (var platform = HeadlessTestPlatform.create(new Size(240, 64), 1f, Color.WHITE)) {
            platform.mount(slider, Material3Theme.light().environment());
            var parts = slider.skin().subParts(slider, new Rect(0, 0, 240, 64));
            assertEquals(3, parts.size());
            assertEquals(RangeSlider.TRACK, parts.get(0).id());
            assertEquals(RangeSlider.LOWER_THUMB, parts.get(1).id());
            assertEquals(RangeSlider.UPPER_THUMB, parts.get(2).id());

            try (var pixels = platform.renderPixels(RESOURCES)) {
                assertColorPresent(pixels.segment(), 0xFF0000);
                assertColorPresent(pixels.segment(), 0x00FF00);
                assertColorPresent(pixels.segment(), 0x0000FF);
                assertColorPresent(pixels.segment(), 0xFF00FF);
            }
        }
    }

    /// MD3 `Slider` renders cleanly with stop indicator dot and pressed narrower pill handle.
    @Test
    void sliderRendersDistinctRestAndPressedStates() {
        var slider = SliderWidget.of(0, 100, 10, 50).showTicks(true);
        try (var platform = HeadlessTestPlatform.create(new Size(240, 64), 1f, Color.WHITE)) {
            platform.mount(slider, Material3Theme.light().environment());
            byte[] rest = capture(platform);
            slider.setPseudoState(PseudoState.PRESSED, true);
            platform.commit();
            for (int i = 0; i < 20; i++) platform.advanceTime(Duration.ofMillis(16));
            byte[] pressed = capture(platform);
            assertFalse(Arrays.equals(rest, pressed));
        }
    }

    /// Copies current rendered RGBA bytes into a heap array.
    private static byte[] capture(HeadlessTestPlatform platform) {
        try (var pixels = platform.renderPixels(RESOURCES)) {
            return pixels.segment().toArray(ValueLayout.JAVA_BYTE);
        }
    }

    /// Renders the latest scene with its composition tracks sampled at the platform clock.
    private static byte[] captureComposed(HeadlessTestPlatform platform) {
        var scene = Objects.requireNonNull(platform.runtime().lastScene());
        int w = Math.round(scene.viewportSize().width() * scene.scaleFactor());
        int h = Math.round(scene.viewportSize().height() * scene.scaleFactor());
        byte[] bytes = new byte[w * h * 4];
        var target = CPURenderTarget.of(MemorySegment.ofArray(bytes), w, h, w * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        var pose = EvaluatedPose.sample(scene.compositionTracks(), platform.nowNanos());
        new CPURenderer().render(scene, pose, target, RESOURCES, null);
        return bytes;
    }

    /// Asserts that an opaque interior pixel matching `rgb` exists inside `image`.
    private static void assertColorPresent(java.lang.foreign.MemorySegment image, int rgb) {
        var layout = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
        int expected = (rgb << 8) | 0xFF;
        for (long i = 0; i < image.byteSize(); i += 4) {
            if (image.get(layout, i) == expected) {
                return;
            }
        }
        fail("Missing expected color #" + Integer.toHexString(rgb));
    }
}
