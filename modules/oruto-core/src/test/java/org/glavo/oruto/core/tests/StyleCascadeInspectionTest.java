package org.glavo.oruto.core.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleOrigin;
import org.glavo.oruto.core.style.StylePropertyTrace;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.StyleSheet;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies on-demand cascade priority inspection across all origins, pseudo-states, and dynamic bindings.
@NotNullByDefault
final class StyleCascadeInspectionTest {
    /// Finds one property trace by key or fails the test.
    private static StylePropertyTrace property(java.util.List<StylePropertyTrace> traces, StyleKey<?> key) {
        return traces.stream().filter(t -> t.key() == key).findFirst()
                .orElseThrow(() -> new AssertionError("Missing trace for " + key.name()));
    }

    /// Checks candidate ordering and winning provenance across CONTROL_DEFAULT, THEME_SHEET, LOCAL_SHEET,
    /// INLINE_OVERRIDE, pseudo-state specificity, and INHERITED values.
    @Test
    void inspectsFullCascadePrecedenceAndOverriddenCandidates() {
        var dynamicOpacity = Signal.ofFloat(0.75f);
        var themeSheet = new StyleBuilder()
                .opacity(0.2f)
                .gap(2f)
                .build();
        var controlDefaults = new StyleBuilder()
                .opacity(0.1f)
                .gap(4f)
                .build();
        var localSheet = new StyleBuilder()
                .variant(v -> v.opacity(0.35f)
                        .pseudo(PseudoState.HOVERED, h -> h.opacity(0.5f)))
                .opacity(dynamicOpacity::get)
                .build();
        var env = Environment.empty().with(StyleSheet.THEME, themeSheet);

        try (var scope = new EffectScope();
             var parent = new StyleResolver(new StyleBuilder().fontSize(18f).build(), scope, () -> {});
             var child = new StyleResolver(localSheet, scope, () -> {}, controlDefaults)) {
            parent.resolve(env, 0, 0, null);
            child.resolve(env, PseudoState.HOVERED.mask(), 0, parent);

            var traces = child.inspectCascade();
            assertThrows(UnsupportedOperationException.class, traces::clear);

            var opacity = property(traces, StyleKey.OPACITY);
            assertEquals("OPACITY", opacity.keyName());
            assertEquals(StyleOrigin.INLINE_OVERRIDE, opacity.winningOrigin());
            assertEquals("0.75", opacity.resolvedValue());
            assertEquals("0.75", opacity.presentedValue());
            assertFalse(opacity.animating());

            var candidates = opacity.candidates();
            assertThrows(UnsupportedOperationException.class, candidates::clear);
            assertEquals(5, candidates.size());
            assertTrue(candidates.getFirst().winning());
            assertEquals(StyleOrigin.INLINE_OVERRIDE, candidates.getFirst().origin());
            assertTrue(candidates.getFirst().dynamic());

            // Overridden candidates appear in descending precedence order below the winner.
            assertFalse(candidates.get(1).winning());
            assertEquals(StyleOrigin.LOCAL_SHEET, candidates.get(1).origin());
            assertEquals(Set.of(PseudoState.HOVERED), candidates.get(1).matchedPseudoStates());
            assertEquals("0.5", candidates.get(1).valueSummary());

            assertEquals(StyleOrigin.LOCAL_SHEET, candidates.get(2).origin());
            assertTrue(candidates.get(2).matchedPseudoStates().isEmpty());
            assertEquals("0.35", candidates.get(2).valueSummary());

            assertEquals(StyleOrigin.THEME_SHEET, candidates.get(3).origin());
            assertEquals("0.2", candidates.get(3).valueSummary());

            assertEquals(StyleOrigin.CONTROL_DEFAULT, candidates.get(4).origin());
            assertEquals("0.1", candidates.get(4).valueSummary());

            var gap = property(traces, StyleKey.GAP);
            assertEquals(StyleOrigin.THEME_SHEET, gap.winningOrigin());
            assertEquals(2, gap.candidates().size());
            assertEquals(StyleOrigin.THEME_SHEET, gap.candidates().getFirst().origin());
            assertEquals(StyleOrigin.CONTROL_DEFAULT, gap.candidates().get(1).origin());

            var fontSize = property(traces, StyleKey.FONT_SIZE);
            assertEquals(StyleOrigin.INHERITED, fontSize.winningOrigin());
            assertEquals("18.0", fontSize.resolvedValue());

            var fg = property(traces, StyleKey.FOREGROUND);
            assertEquals(StyleOrigin.DEFAULT, fg.winningOrigin());
        }
    }

    /// Ensures Widget.inspectStyleCascade() and StyleResolver.inspectCascade(Widget) match and work on demand
    /// even for widgets without a materialized StyleResolver.
    @Test
    void inspectsWidgetOnDemandWithoutMaterializingResolver() {
        var child = new ContainerWidget();
        var root = new ContainerWidget().children(child);
        root.style(s -> s.fontSize(20f));
        try (var ui = new UIRuntime()) {
            ui.mount(root, Environment.empty());
            ui.commitFrame(1);

            var viaWidget = child.inspectStyleCascade();
            var viaStatic = StyleResolver.inspectCascade(child);
            assertEquals(viaWidget, viaStatic);

            var fontSize = property(viaWidget, StyleKey.FONT_SIZE);
            assertEquals(StyleOrigin.INHERITED, fontSize.winningOrigin());
            assertEquals("20.0", fontSize.resolvedValue());

            var fg = property(viaWidget, StyleKey.FOREGROUND);
            assertEquals(StyleOrigin.DEFAULT, fg.winningOrigin());
        }
    }

    /// Verifies StyleKey.name() returns readable built-in names without reflection.
    @Test
    void exposesReadableStyleKeyNames() {
        assertEquals("BACKGROUND", StyleKey.BACKGROUND.name());
        assertEquals("OPACITY", StyleKey.OPACITY.name());
        assertEquals("FONT_SIZE", StyleKey.FONT_SIZE.name());
        assertEquals("CORNER_RADII", StyleKey.CORNER_RADII.name());
    }
}
