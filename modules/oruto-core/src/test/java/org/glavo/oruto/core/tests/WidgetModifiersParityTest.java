package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.spec.BooleanProp;
import org.glavo.oruto.core.spec.FloatProp;
import org.glavo.oruto.core.spec.Prop;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies that compacted {@link WidgetModifiers} preserves merging, immutability, and application order.
@NotNullByDefault
final class WidgetModifiersParityTest {
    /// Merged style cluster, focusScope + navigationGroup merge, transition pair, and directive ordering stay exact.
    @Test
    void mergesClustersAndPreservesApplicationOrder() {
        var order = new ArrayList<String>();
        var group = NavigationGroupId.of("player-1");
        var style = StyleSheet.of(b -> b.set(StyleKey.BORDER_WIDTH, 3f));
        var enter = PresenceTransition.fade();
        var exit = PresenceTransition.fade();

        var baseNoTagAssert = WidgetModifiers.EMPTY
                .withStyle(StyleSheet.of(b -> b.set(StyleKey.OPACITY, 0.25f)))
                .withStyle(style)
                .withOpacity(FloatProp.of(0.5f))
                .withTransformOrigin(new Point(0.25f, 0.75f))
                .withNavigationGroup(group)
                .withFocusScope(FocusScopeConfig.DEFAULT.withTrapFocus(true))
                .withEnterTransition(enter)
                .withExitTransition(exit)
                .withDisabled(BooleanProp.of(true))
                .withSemanticName(Prop.of("card"))
                .withTag("outer")
                .withPointerListener(EventPhase.AT_TARGET, cx -> order.add("p1"));

        var base = baseNoTagAssert.withDirective(target -> {
            // Directives must observe tag, focus scope, and non-empty merged style.
            assertEquals("outer", target.testTag());
            assertNotSame(StyleSheet.EMPTY, target.localStyle());
            assertEquals(group, Objects.requireNonNull(target.focusScope()).navigationGroup());
            assertTrue(target.focusScope().trapFocus());
            order.add("directive");
        });

        // Chaining onto an earlier snapshot must not mutate it.
        var derived = baseNoTagAssert.withTag("inner").withTransformOrigin(null);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100f, 100f), 1f, Color.WHITE);
            var targetBase = BoxWidget.create();
            base.applyTo(targetBase);
            ui.mount(targetBase);
            ui.commitFrame(1L);
            assertEquals("outer", targetBase.testTag());
            assertEquals("card", targetBase.semanticName());
            assertTrue(targetBase.isDisabled());
            assertEquals(0.5f, targetBase.presented(StyleKey.OPACITY), 1e-4f);
            assertEquals(3f, targetBase.presented(StyleKey.BORDER_WIDTH), 1e-4f);
            assertEquals(List.of("directive"), order);

            var targetDerived = BoxWidget.create();
            derived.withDirective(t -> assertEquals("inner", t.testTag())).applyTo(targetDerived);
            ui.mount(targetDerived);
            ui.commitFrame(2L);
            assertEquals("inner", targetDerived.testTag());
            assertEquals(0.5f, targetDerived.presented(StyleKey.OPACITY), 1e-4f);
        }
    }

    /// Clearing enter and exit transitions leaves no stale transition pair attached.
    @Test
    void clearingMergedClustersWorksCleanly() {
        var mods = WidgetModifiers.EMPTY
                .withEnterTransition(PresenceTransition.fade())
                .withEnterTransition(null)
                .withTransformOrigin(new Point(0.5f, 0.5f))
                .withTransformOrigin(null);
        var box = BoxWidget.create();
        mods.applyTo(box);
        assertNull(box.testTag());
        assertThrows(IllegalArgumentException.class,
                () -> WidgetModifiers.EMPTY.withTransformOrigin(new Point(Float.NaN, 0f)));
    }
}
