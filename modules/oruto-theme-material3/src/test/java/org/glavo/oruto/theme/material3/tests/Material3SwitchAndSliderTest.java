package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies MD3 `ToggleSwitch` visual state transitions, `Slider` gap/bubble rendering, and `RangeSlider` parts.
@NotNullByDefault
final class Material3SwitchAndSliderTest {
    /// Blank glyph resolver for font-independent pixel comparisons.
    private static final RenderResources RESOURCES =
            new RenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> false);

    /// Pressing an MD3 `ToggleSwitch` grows its thumb and checked/unchecked produce distinct pixels.
    @Test
    void toggleSwitchChangesPixelsAcrossStates() {
        var checked = Signal.ofBoolean(false);
        var sw = ToggleSwitch.controlled("Power", checked, ignored -> {});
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
        var slider = Slider.of(0, 100, 10, 50).showTicks(true);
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
