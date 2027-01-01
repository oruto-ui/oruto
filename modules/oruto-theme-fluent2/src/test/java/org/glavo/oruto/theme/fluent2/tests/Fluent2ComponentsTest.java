package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.widgets.tests.Fluent2TestFonts;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.component.Fluent2Surface;
import org.glavo.oruto.theme.fluent2.component.Fluent2SurfaceKind;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.theme.fluent2.component.Fluent2Card;
import org.glavo.oruto.theme.fluent2.component.Fluent2Expander;
import org.glavo.oruto.theme.fluent2.component.Fluent2InfoBar;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavItem;
import org.glavo.oruto.theme.fluent2.component.Fluent2Persona;
import org.glavo.oruto.theme.fluent2.component.Fluent2PersonaSize;
import org.glavo.oruto.theme.fluent2.component.Fluent2Presence;
import org.glavo.oruto.theme.fluent2.component.Fluent2SettingsCard;
import org.glavo.oruto.theme.fluent2.component.Fluent2Text;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 116B Fluent 2 declarative component repeat-materialization, interactions,
/// and WinUI 3 vertical Accent pill rendering across Light, Dark, and High-Contrast themes.
@NotNullByDefault
final class Fluent2ComponentsTest {
    private static boolean containsColor(HeadlessTestPlatform h, Color target, int tolerance) {
        int tr = Math.round(target.toSRGB().c0() * 255f);
        int tg = Math.round(target.toSRGB().c1() * 255f);
        int tb = Math.round(target.toSRGB().c2() * 255f);
        try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
            var seg = px.segment();
            for (long i = 0; i < seg.byteSize(); i += 4) {
                int r = seg.get(ValueLayout.JAVA_BYTE, i) & 0xFF;
                int g = seg.get(ValueLayout.JAVA_BYTE, i + 1) & 0xFF;
                int b = seg.get(ValueLayout.JAVA_BYTE, i + 2) & 0xFF;
                if (Math.abs(r - tr) <= tolerance && Math.abs(g - tg) <= tolerance && Math.abs(b - tb) <= tolerance) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void allDeclarativeComponentsMaterializeTwiceIndependently() {
        var specs = List.of(
                Fluent2Surface.of(Fluent2SurfaceKind.CARD, Text.of("Body")),
                Fluent2Text.of("Heading", Fluent2TypeScale.TITLE),
                Fluent2Card.of(Text.of("Card")).interactive(() -> {}),
                Fluent2SettingsCard.of("Display").description("Scale and layout").icon(StandardIcon.EYE).onClick(() -> {}),
                Fluent2InfoBar.of(Fluent2InfoBar.Severity.WARNING, "Heads up", "Check settings").onDismiss(() -> {}),
                Fluent2Expander.of("Advanced", Text.of("Hidden details")).icon(StandardIcon.INFO),
                Fluent2NavItem.of("Search").icon(StandardIcon.SEARCH).selected(true).badge(Text.of("3"))
        );
        for (var spec : specs) {
            var first = spec.materialize();
            var second = spec.materialize();
            assertNotSame(first, second, () -> "Component must materialize fresh instances: " + spec.getClass());
        }
    }

    @Test
    void expanderInfoBarAndSettingsCardInteractionsWork() {
        var expanded = Signal.ofBoolean(false);
        var dismissed = new AtomicBoolean(false);
        var clicked = new AtomicInteger(0);
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(420, 320), 1f, Color.WHITE)) {
            var expander = Fluent2Expander.of("Options", Text.of("Expanded body"))
                    .expanded(expanded, expanded::set)
                    .materialize();
            h.mount(expander, env);
            var toggle = h.findAll(n -> "Options".equals(n.name()) && n.role() == SemanticRole.BUTTON).getFirst();
            h.performAction(toggle, SemanticAction.CLICK);
            assertTrue(expanded.peek(), "Expander toggle must open content");
            h.performAction(toggle, SemanticAction.CLICK);
            assertFalse(expanded.peek(), "Expander toggle must collapse content");

            var infoBar = Fluent2InfoBar.of(Fluent2InfoBar.Severity.ERROR, "Failed", "Try again")
                    .onDismiss(() -> dismissed.set(true))
                    .materialize();
            h.mount(infoBar, env);
            var dismissNode = h.findAll(n -> "Dismiss".equals(n.name())).getFirst();
            h.performAction(dismissNode, SemanticAction.CLICK);
            assertTrue(dismissed.get(), "InfoBar dismiss button must fire callback");

            var settings = Fluent2SettingsCard.of("Network").onClick(clicked::incrementAndGet).materialize();
            h.mount(settings, env);
            var cardNode = h.findAll(n -> "Network".equals(n.name())).getFirst();
            h.click(cardNode);
            assertEquals(1, clicked.get(), "SettingsCard click must invoke onClick");
        }
    }

    @Test
    void navItemRendersVerticalAccentPillAcrossAppearances() {
        for (Theme theme : List.of(Fluent2Theme.light(), Fluent2Theme.dark(), Fluent2Theme.highContrast())) {
            try (var h = HeadlessTestPlatform.create(new Size(220, 48), 1f, theme.palette().canvas())) {
                var nav = Fluent2NavItem.of("Display").icon(StandardIcon.EYE).selected(true).materialize();
                h.mount(nav, theme.environment());
                assertTrue(containsColor(h, theme.palette().accent(), 10),
                        "Selected Fluent2NavItem must render vertical Accent pill in " + theme.appearance());
            }
        }
    }

    @Test
    void personaRendersAllSizeTiersAndPresenceStatesWithMergedSemantics() {
        var env = Fluent2Theme.light().environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
        try (var h = HeadlessTestPlatform.create(new Size(420, 120), 1f, Color.WHITE)) {
            for (var size : Fluent2PersonaSize.values()) {
                for (var presence : Fluent2Presence.values()) {
                    var persona = Fluent2Persona.of("Ada Lovelace")
                            .secondaryText("Engineer")
                            .tertiaryText("UTC+0")
                            .presence(presence)
                            .size(size)
                            .materialize();
                    h.mount(persona, env);
                    h.commit();
                    var found = h.findAll(n -> n.name().startsWith("Ada Lovelace"));
                    assertFalse(found.isEmpty(), "Missing semantic node for " + size + " / " + presence);
                    assertTrue(found.getFirst().name().contains("Engineer"));
                }
            }
        }
    }
}
