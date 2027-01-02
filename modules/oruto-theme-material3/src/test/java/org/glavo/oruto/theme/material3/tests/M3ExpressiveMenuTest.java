package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.M3MenuStyle;
import org.glavo.oruto.theme.material3.M3Styles;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.Menu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.MenuWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies M3 Expressive grouped menu card partitioning, separator-skipping keyboard navigation,
/// and vibrant tertiary-container styling via {@link M3Styles}.
@NotNullByDefault
final class M3ExpressiveMenuTest {

    @Test void groupedMenuDirectivesAndSeparatorSkippingKeyboardNavigation() {
        var menu = (MenuWidget) Menu.of("Actions", List.of(
                        MenuItem.of("Cut", () -> {}),
                        MenuItem.of("Copy", () -> {}),
                        MenuItem.separator(),
                        MenuItem.of("Paste", () -> {}),
                        MenuItem.of("Delete", () -> {})))
                .use(M3Styles.menuGrouped(true))
                .materialize();
        assertTrue(M3Styles.menuGrouped(menu));
        assertEquals(M3MenuStyle.STANDARD, M3Styles.menuStyle(menu));

        var theme = Material3Theme.light();
        var env = theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(320f, 360f), 1f, theme.palette().canvas())) {
            p.mount(menu, env);
            menu.open();
            p.advanceTime(Duration.ofMillis(16));
            assertTrue(menu.isOpen());
            assertEquals(0, menu.highlightedIndex());

            p.runtime().inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.DOWN,
                    null, null, false, null, 0, 16_000_000L));
            p.commit();
            assertEquals(1, menu.highlightedIndex());

            // Pressing Down across the separator at index 2 must jump straight to index 3 ("Paste").
            p.runtime().inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.DOWN,
                    null, null, false, null, 0, 32_000_000L));
            p.commit();
            assertEquals(3, menu.highlightedIndex());
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test void vibrantMenuUsesTertiaryPaletteAndRendersCleanly() {
        var menu = (MenuWidget) Menu.of("Vibrant", List.of(
                        MenuItem.of("Standard", () -> {}),
                        MenuItem.separator(),
                        MenuItem.of("Expressive", () -> {})))
                .use(M3Styles.menuStyle(M3MenuStyle.VIBRANT))
                .use(M3Styles.menuGrouped(true))
                .materialize();
        assertEquals(M3MenuStyle.VIBRANT, M3Styles.menuStyle(menu));
        assertTrue(M3Styles.menuGrouped(menu));

        var theme = Material3Theme.dark();
        var tokens = theme.extension(Material3Tokens.class);
        assertNotNull(tokens);
        assertNotEquals(tokens.colors().surfaceContainer(), tokens.colors().tertiaryContainer());

        var env = theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
        try (var p = HeadlessTestPlatform.create(new Size(320f, 320f), 1f, theme.palette().canvas())) {
            p.mount(menu, env);
            menu.open();
            p.advanceTime(Duration.ofMillis(16));
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }
}
