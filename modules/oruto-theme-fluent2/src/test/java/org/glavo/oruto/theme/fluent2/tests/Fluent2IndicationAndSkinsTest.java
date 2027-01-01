package org.glavo.oruto.theme.fluent2.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.fluent2.Fluent2Indication;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.fluent2.component.Fluent2Card;
import org.glavo.oruto.theme.fluent2.component.Fluent2ListItemWidget;
import org.glavo.oruto.theme.fluent2.component.Fluent2NavItem;
import org.glavo.oruto.widgets.Card;
import org.glavo.oruto.widgets.CardSkin;
import org.glavo.oruto.widgets.CardVariant;
import org.glavo.oruto.widgets.CardWidget;
import org.glavo.oruto.widgets.ListItem;
import org.glavo.oruto.widgets.ListItemSkin;
import org.glavo.oruto.widgets.ListItemWidget;
import org.glavo.oruto.widgets.tests.Fluent2TestFonts;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Fluent 2 installs {@link Fluent2Indication}, registers native {@link CardSkin} and
/// {@link ListItemSkin}, keeps passive controls allocation-free, and drives interaction events.
@NotNullByDefault
final class Fluent2IndicationAndSkinsTest {

    private static Environment env(org.glavo.oruto.theme.Theme theme) {
        return theme.environment().with(TextWidget.FONTS, Fluent2TestFonts.chain());
    }

    @Test void fluent2InstallsIndicationAndDistinctCardListItemSkins() {
        var light = Fluent2Theme.light();
        var dark = Fluent2Theme.dark();
        assertSame(Fluent2Indication.INSTANCE, light.environment().get(Environment.INDICATION));
        assertSame(Fluent2Indication.INSTANCE, dark.environment().get(Environment.INDICATION));

        var cardSkin = CardSkin.resolve(light);
        var listSkin = ListItemSkin.resolve(light);
        assertNotSame(CardSkin.DEFAULT, cardSkin);
        assertNotSame(ListItemSkin.DEFAULT, listSkin);
        assertEquals(8f, cardSkin.cornerRadii(light, Float.NaN).topLeft(), 0.01f);
        assertEquals(4f, listSkin.cornerRadii(light).topLeft(), 0.01f);
        assertEquals(40f, listSkin.minHeight(1, false), 0.01f);
        assertEquals(36f, listSkin.minHeight(1, true), 0.01f);
        assertNotEquals(cardSkin.borderWidth(light, CardVariant.FILLED, false),
                CardSkin.DEFAULT.borderWidth(light, CardVariant.FILLED, false));
    }

    @Test void neutralCardAndListItemDriveFluent2IndicationWithZeroIdleTickers() {
        var theme = Fluent2Theme.light();
        var clicks = new AtomicInteger();
        var card = (CardWidget) Card.of(Text.of("Fluent Card")).onClick(clicks::incrementAndGet).materialize();
        assertNotNull(card.interactionSource());
        var presses = new AtomicInteger();
        card.interactionSource().subscribe(i -> {
            if (i instanceof PressInteraction.Press) presses.incrementAndGet();
        });

        var passiveCard = (CardWidget) Card.of(Text.of("Passive")).materialize();
        assertNull(passiveCard.interactionSource());

        var passiveRow = (ListItemWidget) ListItem.of("Passive Row").materialize();
        assertNull(passiveRow.interactionSource());

        try (var p = HeadlessTestPlatform.create(new Size(320f, 160f), 1f, theme.palette().canvas())) {
            p.mount(card, env(theme));
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(0, p.runtime().activeTickers());
            p.movePointer(40f, 24f, PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(0, p.runtime().activeTickers());
            p.click(40f, 24f);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(1, presses.get());
            assertEquals(1, clicks.get());
            assertEquals(0, p.runtime().activeTickers());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test void fluent2ListItemNavItemAndCardWireInteractionSourceOnlyWhenInteractive() {
        var theme = Fluent2Theme.light();
        var passive = Fluent2ListItemWidget.of("Passive");
        assertNull(passive.interactionSource());

        var clicks = new AtomicInteger();
        var presses = new AtomicInteger();
        var interactive = Fluent2ListItemWidget.of("Row").onClick(clicks::incrementAndGet);
        assertNotNull(interactive.interactionSource());
        interactive.interactionSource().subscribe(i -> {
            if (i instanceof PressInteraction.Press) presses.incrementAndGet();
        });

        try (var p = HeadlessTestPlatform.create(new Size(300f, 120f), 1f, theme.palette().canvas())) {
            p.mount(interactive, env(theme));
            p.advanceTime(Duration.ofMillis(16));
            p.movePointer(40f, 18f, PointerKind.MOUSE);
            p.click(40f, 18f);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(1, presses.get());
            assertEquals(1, clicks.get());
            assertEquals(0, p.runtime().activeTickers());
        }

        // Also smoke-render interactive Fluent2Card and Fluent2NavItem under Fluent2Indication.
        var sel = Signal.ofBoolean(true);
        try (var p = HeadlessTestPlatform.create(new Size(320f, 140f), 1f, theme.palette().canvas())) {
            p.mount(Fluent2Card.of(Fluent2NavItem.of("Home").selected(sel).onClick(() -> {})).onClick(() -> {}).materialize(),
                    env(theme));
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(0, p.runtime().activeTickers());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }
}
