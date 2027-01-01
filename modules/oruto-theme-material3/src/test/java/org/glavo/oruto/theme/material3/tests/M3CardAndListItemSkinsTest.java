package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.M3Indication;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.Card;
import org.glavo.oruto.widgets.CardSkin;
import org.glavo.oruto.widgets.CardVariant;
import org.glavo.oruto.widgets.ListItem;
import org.glavo.oruto.widgets.ListItemSkin;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Material Design 3 registers native {@link CardSkin} and {@link ListItemSkin}
/// alongside {@link M3Indication} so lookless {@code Card} and {@code ListItem} inherit MD3 styling.
@NotNullByDefault
final class M3CardAndListItemSkinsTest {

    @Test void material3RegistersCardAndListItemSkinsUsingTokens() {
        var theme = Material3Theme.light();
        var tokens = theme.extension(Material3Tokens.class);
        assertNotNull(tokens);
        assertSame(M3Indication.INSTANCE, theme.environment().get(Environment.INDICATION));

        var cardSkin = CardSkin.resolve(theme);
        var listSkin = ListItemSkin.resolve(theme);
        assertNotSame(CardSkin.DEFAULT, cardSkin);
        assertNotSame(ListItemSkin.DEFAULT, listSkin);
        assertEquals(tokens.colors().surfaceContainerLow(),
                cardSkin.background(theme, CardVariant.ELEVATED, false));
        assertEquals(tokens.colors().secondaryContainer(),
                listSkin.background(theme, true));
        assertEquals(0f, listSkin.cornerRadii(theme).topLeft(), 0.01f);
        assertEquals(56f, listSkin.minHeight(1, false), 0.01f);
    }

    @Test void neutralCardAndListItemRenderUnderMaterial3() {
        var theme = Material3Theme.dark();
        var env = theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(360f, 160f), 1f, theme.palette().canvas())) {
            var card = Card.of(ListItem.of("M3 Row").supportingText("Styled via ListItemSkin")
                    .selected(Signal.ofBoolean(true))).variant(CardVariant.ELEVATED).materialize();
            p.mount(card, env);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(0, p.runtime().activeTickers());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }
}
