package org.glavo.oruto.theme.material3.tests;

import java.time.Duration;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeScope;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButton;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Cross-pack test verifying {@link ThemeScope} switches seamlessly into Material Design 3 dark islands.
@NotNullByDefault
final class CrossThemeScopeTest {
    @Test void nestedMaterial3DarkIslandInsideLightWindowUsesMaterial3TokensAndSkins() {
        var outer = Themes.light();
        var inner = Material3Theme.dark();

        var outerBtn = ActionButton.of("Outer", () -> {}).materialize();
        var innerBtn = ActionButton.of("Inner", () -> {}).materialize();
        var innerText = Text.of("Inner text").materialize();
        var innerInput = TextInput.create();

        var root = Flex.block(
                () -> outerBtn,
                ThemeScope.of(inner, Flex.block(
                        () -> innerBtn,
                        () -> innerText,
                        () -> innerInput))).materialize();

        try (var p = HeadlessTestPlatform.create(new Size(640f, 320f), 1f, outer.palette().canvas())) {
            p.mount(root, outer.environment().with(TextWidget.FONTS, M3TestFonts.chain()));
            p.advanceTime(Duration.ofMillis(16));

            assertNull(Theme.from(outerBtn.environment()).extension(Material3Tokens.class));
            assertNotNull(Theme.from(innerBtn.environment()).extension(Material3Tokens.class));
            assertNotNull(Theme.from(innerInput.environment()).extension(Material3Tokens.class));
            assertEquals(ThemeAppearance.LIGHT, Theme.from(outerBtn.environment()).appearance());
            assertEquals(ThemeAppearance.DARK, Theme.from(innerBtn.environment()).appearance());
            assertEquals(ThemeAppearance.DARK, Theme.from(innerText.environment()).appearance());
        }
    }
}
