package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleOrigin;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.scene.Brush;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Reactive cascade and motion at deterministic frame times.
@NotNullByDefault
final class StyleTest {
    /// Inspection distinguishes inherited bindings from control defaults and dormant rules.
    @Test
    void inspection() {
        var value = Signal.ofFloat(12f);
        try (var scope = new EffectScope();
             var parent = new StyleResolver(new StyleBuilder().bind(StyleKey.FONT_SIZE, value::get).build(), scope, () -> {});
             var child = new StyleResolver(new StyleBuilder().opacity(0.5f).build(), scope, () -> {},
                     new StyleBuilder().gap(3f).build())) {
            var env = Environment.empty();
            parent.resolve(env, 0, 0, null);
            child.resolve(env, 0, 0, parent);
            var samples = child.inspect();
            assertThrows(UnsupportedOperationException.class, samples::clear);
            var font = samples.stream().filter(e -> e.key() == StyleKey.FONT_SIZE).findFirst().orElseThrow();
            assertEquals(StyleOrigin.INHERITED, font.origin());
            assertTrue(font.dynamic());
            assertEquals(12f, font.presentedValue());
            assertTrue(samples.stream().anyMatch(e -> e.key() == StyleKey.GAP && e.origin() == StyleOrigin.CONTROL_DEFAULT));
            assertTrue(samples.stream().anyMatch(e -> e.key() == StyleKey.OPACITY && e.origin() == StyleOrigin.APPLICATION));
            assertTrue(samples.stream().anyMatch(e -> e.key() == StyleKey.FOREGROUND && e.origin() == StyleOrigin.DEFAULT));
        }
    }

    /// Pseudo-state specificity breaks ties within a layer, including inline and forced colors.
    @Test
    void specificity() {
        var normal = Brush.solid(Color.WHITE);
        var hover = Brush.solid(Color.BLACK);
        var pressed = Brush.solid(Color.srgb(1, 0, 0));
        var env = Environment.empty();
        int hovered = PseudoState.HOVERED.mask();
        int both = hovered | PseudoState.PRESSED.mask();
        var sheet = new StyleBuilder().pseudo(PseudoState.HOVERED, h -> h
                .pseudo(PseudoState.PRESSED, p -> p.bg(pressed)).bg(hover))
                .bg(normal).forcedColors(f -> f.bg(pressed).pseudo(PseudoState.HOVERED, h -> h.bg(normal))).build();
        try (var scope = new EffectScope(); var resolver = new StyleResolver(sheet, scope, () -> {})) {
            resolver.resolve(env, 0, 0, null);
            assertEquals(normal, resolver.presented(StyleKey.BACKGROUND));
            resolver.resolve(env, hovered, 1, null);
            assertEquals(hover, resolver.presented(StyleKey.BACKGROUND));
            resolver.resolve(env, both, 2, null);
            assertEquals(pressed, resolver.presented(StyleKey.BACKGROUND));
            resolver.resolve(env.with(Environment.HIGH_CONTRAST, true), both, 3, null);
            assertEquals(normal, resolver.presented(StyleKey.BACKGROUND));
            resolver.replace(new StyleBuilder().variant(v -> v.pseudo(PseudoState.HOVERED, h -> h.bg(hover)))
                    .bg(normal).build());
            resolver.resolve(env, hovered, 4, null);
            assertEquals(normal, resolver.presented(StyleKey.BACKGROUND));
            resolver.replace(new StyleBuilder().theme(t -> t.bg(normal).pseudo(PseudoState.HOVERED, h -> h.bg(hover)))
                    .variant(v -> v.bg(pressed)).build());
            resolver.resolve(env, hovered, 5, null);
            assertEquals(pressed, resolver.presented(StyleKey.BACKGROUND));
        }
    }

    /// Priority is independent of declaration order and losing bindings are dormant.
    @Test
    void cascade() {
        var opacity = Signal.ofFloat(0.7f);
        var theme = new StyleBuilder().opacity(0.1f).fontSize(10).build();
        var policy = new StyleBuilder().opacity(0.9f).build();
        var env = Environment.empty().with(StyleSheet.THEME, theme).with(StyleSheet.FORCED_COLORS, policy);
        var widget = new ContainerWidget().style(s -> s
                .opacity(opacity::get)
                .pseudo(PseudoState.HOVERED, p -> p.opacity(0.5f))
                .variant(v -> v.opacity(0.3f)));
        var themed = new ContainerWidget();
        var variant = new ContainerWidget().style(s -> s
                .pseudo(PseudoState.HOVERED, p -> p
                        .pseudo(PseudoState.PRESSED, both -> both.opacity(0.6f))
                        .opacity(0.5f))
                .variant(v -> v.opacity(0.3f)));
        var parent = new ContainerWidget().children(themed, widget, variant).style(s -> s.fontSize(16));
        try (var runtime = new UiRuntime()) {
            runtime.mount(parent, env);
            runtime.commitFrame(1);
            assertEquals(0.1f, themed.target(StyleKey.OPACITY));
            assertEquals(16f, themed.presented(StyleKey.FONT_SIZE));
            assertEquals(0.3f, variant.target(StyleKey.OPACITY));
            runtime.runEventBatch(() -> {
                variant.setPseudoState(PseudoState.HOVERED, true);
                widget.setPseudoState(PseudoState.HOVERED, true);
            });
            runtime.commitFrame(2);
            assertEquals(0.5f, variant.presented(StyleKey.OPACITY));
            assertEquals(0.5f, widget.presented(StyleKey.OPACITY));
            runtime.runEventBatch(() -> variant.setPseudoState(PseudoState.PRESSED, true));
            runtime.commitFrame(3);
            assertEquals(0.6f, variant.target(StyleKey.OPACITY));
        }
        var calls = new AtomicInteger();
        var sheet = new StyleBuilder().opacity(opacity::get).build();
        try (var scope = new EffectScope();
             var resolver = new StyleResolver(sheet, scope, calls::incrementAndGet)) {
            resolver.resolve(env, 0, 0, null);
            resolver.resolve(env.with(Environment.HIGH_CONTRAST, true), 0, 1, null);
            assertEquals(0.9f, resolver.presented(StyleKey.OPACITY));
            opacity.set(0.2f);
            assertEquals(0, calls.get());
            resolver.resolve(env, 0, 2, null);
            assertEquals(0.2f, resolver.target(StyleKey.OPACITY));
        }
        opacity.set(0.4f);
        assertEquals(0, calls.get());
    }

    /// A losing binding must neither run nor enqueue invalidations.
    @Test
    void subscribesOnlyToWinningRules() {
        var low = Signal.ofFloat(0.2f);
        var high = Signal.ofFloat(0.8f);
        var calls = new AtomicInteger();
        var sheet = new StyleBuilder()
                .variant(v -> v.opacity(low::get))
                .pseudo(PseudoState.HOVERED, p -> p.opacity(high::get))
                .forcedColors(p -> p.opacity(1f)).build();
        try (var scope = new EffectScope();
             var resolver = new StyleResolver(sheet, scope, calls::incrementAndGet)) {
            var env = Environment.empty();
            resolver.resolve(env, 0, 0, null);
            low.set(0.1f);
            assertEquals(1, calls.get());
            int hover = PseudoState.HOVERED.mask();
            resolver.resolve(env, hover, 1, null);
            assertEquals(0.8f, resolver.target(StyleKey.OPACITY));
            low.set(0.3f);
            assertEquals(1, calls.get());
            high.set(0.6f);
            assertEquals(2, calls.get());
            resolver.resolve(env.with(Environment.HIGH_CONTRAST, true), hover, 2, null);
            assertEquals(1f, resolver.presented(StyleKey.OPACITY));
            high.set(0.9f);
            assertEquals(2, calls.get());
        }
    }

    /// Binding pulls run in phase four. Interrupting a UI-only tween keeps the current sample.
    @Test
    void tween() {
        var value = Signal.ofFloat(0f);
        try (var runtime = new UiRuntime()) {
            var widget = new ContainerWidget().style(s -> s.opacity(() -> {
                assertEquals(CommitPhase.STYLE_RESOLUTION, runtime.currentPhase());
                return value.get();
            }).transition(StyleKey.OPACITY, new TweenTransition(100_000_000L, t -> t)));
            runtime.mount(widget);
            runtime.commitFrame(0);
            assertFalse(runtime.hasPendingWork());
            runtime.runEventBatch(() -> value.set(1));
            runtime.commitFrame(10_000_000L);
            assertEquals(1f, widget.target(StyleKey.OPACITY));
            assertEquals(0f, widget.presented(StyleKey.OPACITY));
            var sample = widget.inspectStyles().getFirst();
            assertTrue(sample.animating());
            assertTrue(sample.dynamic());
            assertEquals(1f, sample.targetValue());
            assertEquals(0f, sample.presentedValue());
            assertTrue(runtime.hasPendingWork());
            runtime.commitFrame(60_000_000L);
            assertEquals(0.5f, widget.presented(StyleKey.OPACITY), 0.0001f);
            runtime.runEventBatch(() -> value.set(0));
            runtime.commitFrame(60_000_000L);
            assertEquals(0.5f, widget.presented(StyleKey.OPACITY), 0.0001f);
            runtime.commitFrame(61_000_000L);
            assertTrue(widget.presented(StyleKey.OPACITY) > 0.5f);
            runtime.commitFrame(160_000_000L);
            assertEquals(0f, widget.presented(StyleKey.OPACITY));
            assertFalse(runtime.hasPendingWork());
        }
    }

    /// Replacing a sheet detaches the old expression and starts a UI tween at the last presentation.
    @Test
    void replacesLiveSheet() {
        var old = Signal.ofFloat(0f);
        var widget = new ContainerWidget().style(s -> s.opacity(old::get));
        var transition = new TweenTransition(100, t -> t);
        try (var runtime = new UiRuntime()) {
            runtime.mount(widget);
            runtime.commitFrame(0);
            runtime.runEventBatch(() -> widget.style(s -> s.opacity(1f).transition(StyleKey.OPACITY, transition)));
            runtime.commitFrame(1);
            assertEquals(0f, widget.presented(StyleKey.OPACITY));
            assertEquals(1f, widget.target(StyleKey.OPACITY));
            runtime.commitFrame(51);
            assertEquals(0.5f, widget.presented(StyleKey.OPACITY));
            runtime.commitFrame(101);
            assertEquals(1f, widget.presented(StyleKey.OPACITY));
            old.set(0.25f);
            assertFalse(runtime.hasPendingWork());
        }
    }

    /// A reversed spring travels briefly in the old direction before settling.
    @Test
    void springAndReducedMotion() {
        for (boolean reduced : new boolean[]{false, true}) {
            var value = Signal.ofFloat(0f);
            var widget = new ContainerWidget().style(s -> s.bind(StyleKey.GAP, value::get)
                    .transition(StyleKey.GAP, new SpringTransition(SpringSpec.SMOOTH)));
            try (var runtime = new UiRuntime()) {
                runtime.mount(widget, Environment.empty().with(Environment.REDUCED_MOTION, reduced));
                runtime.commitFrame(0);
                runtime.runEventBatch(() -> value.set(10));
                runtime.commitFrame(10_000_000L);
                if (reduced) {
                    assertEquals(10f, widget.presented(StyleKey.GAP));
                    assertFalse(runtime.hasPendingWork());
                    continue;
                }
                runtime.commitFrame(60_000_000L);
                float midway = widget.presented(StyleKey.GAP);
                assertTrue(midway > 0 && midway < 10);
                runtime.runEventBatch(() -> value.set(0));
                runtime.commitFrame(60_000_000L);
                assertEquals(midway, widget.presented(StyleKey.GAP));
                runtime.commitFrame(61_000_000L);
                assertTrue(widget.presented(StyleKey.GAP) > midway);
                runtime.commitFrame(3_000_000_000L);
                assertEquals(0f, widget.presented(StyleKey.GAP));
                assertFalse(runtime.hasPendingWork());
            }
        }
    }

    /// Geometry and color use their typed interpolators and dirty domains.
    @Test
    void typedMotionAndSnapshotIsolation() {
        var tween = new TweenTransition(100, Easing.LINEAR);
        var builder = new StyleBuilder().variant(s -> s.rounded(2))
                .pseudo(PseudoState.HOVERED, s -> s.rounded(10).foreground(Color.WHITE).gap(4))
                .transition(StyleKey.CORNER_RADII, tween).transition(StyleKey.FOREGROUND, tween);
        var sheet = builder.build();
        builder.rounded(99);
        try (var scope = new EffectScope();
             var resolver = new StyleResolver(sheet, scope, () -> fail("Static styles have no subscriptions"))) {
            var env = Environment.empty();
            int active = PseudoState.HOVERED.mask();
            assertEquals(DirtyDomain.PAINT.mask(), resolver.resolve(env, 0, 0, null));
            assertEquals(DirtyDomain.LAYOUT.mask(), resolver.resolve(env, active, 1, null));
            assertEquals(DirtyDomain.PAINT.mask(), resolver.resolve(env, active, 51, null));
            assertEquals(CornerRadii.all(6), resolver.presented(StyleKey.CORNER_RADII));
            assertEquals(Color.BLACK.lerpOklab(Color.WHITE, 0.5f), resolver.presented(StyleKey.FOREGROUND));
            resolver.resolve(env.with(Environment.REDUCED_MOTION, true), active, 52, null);
            assertEquals(Color.WHITE, resolver.presented(StyleKey.FOREGROUND));
            assertFalse(resolver.isAnimating());
        }
    }

    /// Inherited font weight propagates through intermediate unstyled containers.
    @Test
    void inheritedFontWeightPropagatesThroughContainers() {
        var leaf = new ContainerWidget();
        var middle = new ContainerWidget().children(leaf);
        var root = new ContainerWidget().children(middle).style(s -> s.fontWeight(700f));
        try (var runtime = new UiRuntime()) {
            runtime.mount(root);
            runtime.commitFrame(1);
            assertEquals(700f, leaf.presented(StyleKey.FONT_WEIGHT));
            runtime.runEventBatch(() -> root.style(s -> s.fontWeight(300f)));
            runtime.commitFrame(2);
            assertEquals(300f, leaf.presented(StyleKey.FONT_WEIGHT));
        }
    }

    /// Theme FORCED rules cannot be overridden by normal local rules when high contrast is enabled.
    @Test
    void themeForcedLayerBeatsLocalNormalRule() {
        var theme = new StyleBuilder().forcedColors(s -> s.opacity(0.95f)).build();
        var local = new StyleBuilder().opacity(0.25f).build();
        var env = Environment.empty().with(StyleSheet.THEME, theme).with(Environment.HIGH_CONTRAST, true);
        try (var scope = new EffectScope();
             var resolver = new StyleResolver(local, scope, () -> {})) {
            resolver.resolve(env, 0, 0, null);
            assertEquals(0.95f, resolver.presented(StyleKey.OPACITY));
        }
    }

    /// Inherited properties with a local hover override still animate smoothly when exiting hover.
    @Test
    void inheritedPropertyAnimatesOnHoverExit() {
        var sheet = new StyleBuilder()
                .transition(StyleKey.FOREGROUND, new TweenTransition(100_000_000L, Easing.LINEAR))
                .pseudo(PseudoState.HOVERED, s -> s.foreground(Color.WHITE))
                .build();
        var env = Environment.empty();
        try (var scope = new EffectScope();
             var resolver = new StyleResolver(sheet, scope, () -> {})) {
            resolver.resolve(env, PseudoState.HOVERED.mask(), 0, null);
            resolver.resolve(env, PseudoState.HOVERED.mask(), 200_000_000L, null);
            assertEquals(Color.WHITE, resolver.presented(StyleKey.FOREGROUND));
            resolver.resolve(env, 0, 200_000_000L, null);
            resolver.resolve(env, 0, 250_000_000L, null);
            assertNotEquals(StyleKey.FOREGROUND.defaultValue(), resolver.presented(StyleKey.FOREGROUND));
            assertNotEquals(Color.WHITE, resolver.presented(StyleKey.FOREGROUND));
        }
    }

    /// Environment honors explicit null overrides, implements equality, and avoids redundant copies.
    @Test
    void environmentNullOverridesAndEquality() {
        var key = org.glavo.oruto.core.environment.EnvironmentKey.of(() -> "default");
        var env = Environment.empty().with(key, "a");
        assertSame(env, env.with(key, "a"));
        assertEquals(env, Environment.empty().with(key, "a"));
        assertEquals(env.hashCode(), Environment.empty().with(key, "a").hashCode());
        var nulled = env.with(key, null);
        assertTrue(nulled.containsLocal(key));
        assertNull(nulled.get(key));
        assertSame(nulled, nulled.with(key, null));
    }

    /// Inherited theme rules still override control defaults even when a parent shares the same theme.
    @Test
    void themeRuleOverridesControlDefaultUnderSameTheme() {
        var theme = new StyleBuilder().foreground(Color.srgb(0.2f, 0.4f, 0.8f)).build();
        var defaults = new StyleBuilder().foreground(Color.srgb(0.9f, 0.1f, 0.1f)).build();
        var env = Environment.empty().with(StyleSheet.THEME, theme);
        try (var scope = new EffectScope();
             var parent = new StyleResolver(StyleSheet.EMPTY, scope, () -> {});
             var child = new StyleResolver(StyleSheet.EMPTY, scope, () -> {}, defaults)) {
            parent.resolve(env, 0, 0, null);
            child.resolve(env, 0, 0, parent);
            assertEquals(Color.srgb(0.2f, 0.4f, 0.8f), child.presented(StyleKey.FOREGROUND));
        }
    }
}
