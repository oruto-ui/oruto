package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.util.Objects;

import static org.glavo.oruto.core.control.RangeSlider.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies independent part state, declaration lifetimes and rasterized overrides.
@NotNullByDefault
final class PartStyleTest {
    /// The same name on two different controls does not establish a shared identity.
    @Test
    void identitiesAndLayers() {
        var other = PartId.of(TRACK.name());
        var defaults = new StyleBuilder().part(TRACK, p -> p.opacity(.1f)).build();
        var theme = new StyleBuilder().part(TRACK, p -> p.opacity(.2f))
                .part(other, p -> p.opacity(.3f)).build();
        var local = new StyleBuilder().part(TRACK, p -> p.opacity(.4f))
                .part(TRACK, p -> p.opacity(.5f)).build();
        var policy = new StyleBuilder().part(TRACK, p -> p.opacity(.6f))
                .part(INDICATOR, p -> p.opacity(.7f)).build();
        var env = Environment.empty().with(StyleSheet.THEME, theme).with(StyleSheet.FORCED_COLORS, policy);
        try (var scope = new EffectScope(); var resolver = new StyleResolver(local, scope, () -> {}, defaults)) {
            resolver.resolve(env, 0, 0, null);
            assertEquals(.5f, resolver.partPresentedOrNull(TRACK, StyleKey.OPACITY));
            assertEquals(.3f, resolver.partPresentedOrNull(other, StyleKey.OPACITY));
            assertFalse(resolver.hasPart(INDICATOR));
            assertFalse(resolver.hasPartValue(TRACK, StyleKey.FONT_SIZE));
            resolver.resolve(env.with(Environment.HIGH_CONTRAST, true), 0, 1, null);
            assertEquals(.6f, resolver.partTargetOrNull(TRACK, StyleKey.OPACITY));
            assertTrue(resolver.hasPart(INDICATOR));
            resolver.replace(StyleSheet.EMPTY);
            resolver.resolve(env, 0, 2, null);
            assertFalse(resolver.hasPart(INDICATOR));
            assertEquals(.2f, resolver.partTargetOrNull(TRACK, StyleKey.OPACITY));
            resolver.resolve(Environment.empty(), 0, 3, null);
            assertEquals(.1f, resolver.partTargetOrNull(TRACK, StyleKey.OPACITY));
            assertFalse(resolver.hasPart(other));
        }
        assertThrows(IllegalStateException.class, () -> new StyleBuilder().part(TRACK,
                p -> p.pseudo(PseudoState.PRESSED, h -> h.part(other, nested -> nested.bg(Color.BLACK)))));
    }

    /// Only the matching thumb responds to hover, while disabled state reaches all parts.
    @Test
    void stateAndPixels() {
        var slider = RangeSlider.of(0, 100, 1, 25, 75);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(180, 32), 1, Color.WHITE);
            ui.mount(slider);
            ui.commitFrame(0);
            assertTrue(slider.inspectPartStyles().isEmpty());
            assertNotEquals(0xff0000, rgb(render(ui), 20));
            slider.style(s -> s.part(TRACK, p -> p.background(Color.srgb(1, 0, 0)))
                    .part(INDICATOR, p -> p.background(Brush.solid(Color.srgb(0, 1, 0))))
                    .part(LOWER_THUMB, p -> p.bg(Color.srgb(0, 0, 1)).pseudo(PseudoState.HOVERED, h -> h.bg(Color.WHITE)))
                    .part(UPPER_THUMB, p -> p.bg(Color.BLACK).pseudo(PseudoState.HOVERED,
                            h -> h.bg(Color.srgb(1, 0, 1)).cursor(CursorShape.GRABBING)))
                    .pseudo(PseudoState.DISABLED, d -> d.part(TRACK, p -> p.bg(Color.WHITE))
                            .part(INDICATOR, p -> p.bg(Color.WHITE)).part(LOWER_THUMB, p -> p.bg(Color.WHITE))
                            .part(UPPER_THUMB, p -> p.bg(Color.WHITE))));
            ui.commitFrame(1);
            assertFalse(slider.hasPartStyle(UPPER_THUMB, StyleKey.CURSOR));
            assertEquals(0, rgb(render(ui), 131));
            slider.setPseudoState(PseudoState.HOVERED, true);
            slider.setPartPseudoState(UPPER_THUMB, PseudoState.HOVERED, true);
            ui.commitFrame(2);
            assertEquals(CursorShape.GRABBING, slider.cursorShape(UPPER_THUMB, false, false));
            var image = render(ui);
            assertEquals(0xff0000, rgb(image, 20));
            assertEquals(0x00ff00, rgb(image, 90));
            assertEquals(0x0000ff, rgb(image, 49));
            assertEquals(0xff00ff, rgb(image, 131));
            slider.disabled(true);
            ui.commitFrame(3);
            for (var id : java.util.List.of(TRACK, INDICATOR, LOWER_THUMB, UPPER_THUMB)) {
                assertEquals(Brush.solid(Color.WHITE), slider.partTargetOrNull(id, StyleKey.BACKGROUND));
            }
        }
    }

    /// A thumb can show a gradient, an inner stroke, or reveal the range beneath it.
    @Test
    void gradientAndOpacity() {
        var slider = RangeSlider.of(0, 100, 1, 25, 75);
        var ramp = Gradient.linear(47, 16, 51, 16, Color.BLACK, Color.WHITE);
        slider.style(s -> s.part(LOWER_THUMB, p -> p.bg(ramp).borderWidth(2).borderColor(Color.srgb(1, 0, 0)))
                .part(INDICATOR, p -> p.bg(Color.srgb(0, 1, 0)))
                .part(UPPER_THUMB, p -> p.bg(Color.BLACK).opacity(0)));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(180, 32), 1, Color.WHITE);
            ui.mount(slider);
            ui.commitFrame(0);
            var image = render(ui);
            assertEquals(0xff0000, rgb(image, 42));
            assertEquals(0, rgb(image, 46));
            assertEquals(0xffffff, rgb(image, 52));
            assertEquals(0x00ff00, rgb(image, 129));
        }
    }

    /// A state-only override stays available until its outgoing transition settles.
    @Test
    void fallbackAfterTransition() {
        var sheet = new StyleBuilder().part(TRACK, p -> p
                .pseudo(PseudoState.HOVERED, h -> h.opacity(.5f))
                .transition(StyleKey.OPACITY, new TweenTransition(100, Easing.LINEAR))).build();
        try (var scope = new EffectScope(); var resolver = new StyleResolver(sheet, scope, () -> {})) {
            var env = Environment.empty();
            resolver.resolve(env, PseudoState.HOVERED.mask(), 0, null);
            assertEquals(.5f, resolver.partPresentedOrNull(TRACK, StyleKey.OPACITY));
            resolver.resolve(env, 0, 10, null);
            resolver.resolve(env, 0, 60, null);
            assertTrue(resolver.isAnimating());
            assertEquals(.75f, resolver.partPresentedOrNull(TRACK, StyleKey.OPACITY));
            resolver.resolve(env, 0, 110, null);
            assertNull(resolver.partPresentedOrNull(TRACK, StyleKey.OPACITY));
            assertFalse(resolver.isAnimating());
        }
    }

    /// A disabled ancestor supplies the disabled state even without a hit-test entry.
    @Test
    void disabledAncestor() {
        var slider = RangeSlider.of(0, 100, 1, 25, 75);
        slider.style(s -> s.pseudo(PseudoState.DISABLED, d -> d.part(LOWER_THUMB, p -> p.opacity(.5f))));
        try (var ui = new UIRuntime()) {
            ui.mount(new ContainerWidget().children(slider).disabled(true));
            ui.commitFrame(0);
            assertEquals(.5f, slider.partPresentedOrNull(LOWER_THUMB, StyleKey.OPACITY));
        }
    }

    /// Reactive parts advance on the style clock and release subscriptions on replacement and unmount.
    @Test
    void subscriptionsAndMotion() {
        var slider = RangeSlider.of(0, 100, 1, 25, 75);
        var value = Signal.of(Brush.solid(Color.BLACK));
        var sheet = new StyleBuilder().part(UPPER_THUMB, p -> p.bind(StyleKey.BACKGROUND, value::get))
                .part(UPPER_THUMB, p -> p.transition(StyleKey.BACKGROUND, new TweenTransition(100, Easing.LINEAR))).build();
        slider.style(sheet);
        try (var ui = new UIRuntime()) {
            ui.mount(slider);
            ui.commitFrame(0);
            value.set(Brush.solid(Color.WHITE));
            assertTrue(ui.hasPendingWork());
            ui.commitFrame(10);
            ui.commitFrame(60);
            assertEquals(value.get(), slider.partTargetOrNull(UPPER_THUMB, StyleKey.BACKGROUND));
            @Nullable var mid = slider.partPresentedOrNull(UPPER_THUMB, StyleKey.BACKGROUND);
            assertNotNull(mid);
            assertNotEquals(Brush.solid(Color.BLACK), mid);
            assertNotEquals(value.get(), mid);
            assertTrue(ui.hasPendingWork());
            ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(70);
            assertEquals(value.get(), slider.partPresentedOrNull(UPPER_THUMB, StyleKey.BACKGROUND));
            assertFalse(ui.hasPendingWork());
            slider.style(StyleSheet.EMPTY);
            ui.commitFrame(80);
            assertTrue(slider.inspectPartStyles().isEmpty());
            value.set(Brush.solid(Color.BLACK));
            assertFalse(ui.hasPendingWork());
            slider.style(sheet);
            ui.commitFrame(90);
            ui.unmount();
            ui.commitFrame(100);
            value.set(Brush.solid(Color.WHITE));
            assertFalse(ui.hasPendingWork());
        }
    }

    /// Captures the committed range slider in straight RGBA.
    private static byte[] render(UIRuntime ui) {
        var bytes = new byte[180 * 32 * 4];
        var target = CPURenderTarget.of(MemorySegment.ofArray(bytes), 180, 32, 720,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        new CPURenderer().render(Objects.requireNonNull(ui.lastScene()), target);
        return bytes;
    }

    /// Samples an interior pixel on the track center line.
    private static int rgb(byte[] bytes, int x) {
        int i = (16 * 180 + x) * 4;
        return (bytes[i] & 255) << 16 | (bytes[i + 1] & 255) << 8 | (bytes[i + 2] & 255);
    }
}
