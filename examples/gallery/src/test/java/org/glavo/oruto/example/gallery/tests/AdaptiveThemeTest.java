package org.glavo.oruto.example.gallery.tests;
import org.glavo.oruto.theme.AdaptiveNavigationMode;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.fluent2.Fluent2Themes;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Exercises all gallery theme packs without a dependency from widgets to theme modules.
@NotNullByDefault
class AdaptiveThemeTest {
    /// The installed theme selects navigation without resizing or application overrides.
    @Test void switchTheme() {
        var theme = Signal.of(Spectrum2Theme.light());
        var shell = AdaptiveScaffoldWidget.controlled(List.of(AdaptiveDestination.of("home", "Home", null)),
                Signal.of("home"), _ -> {}, BoxWidget::create);
        try (var app = HeadlessTestPlatform.create(new Size(500, 800), 1, Color.WHITE)) {
            app.mount(shell, Theme.dynamic(theme).environment());
            app.commit();
            assertEquals(AdaptiveNavigationMode.DRAWER, shell.activeMode().peek());
            theme.set(Material3Theme.light());
            app.commit();
            assertEquals(AdaptiveNavigationMode.BOTTOM_BAR, shell.activeMode().peek());
            theme.set(Fluent2Themes.light());
            app.commit();
            assertEquals(AdaptiveNavigationMode.DRAWER, shell.activeMode().peek());
            theme.set(Fluent2Themes.dark());
            app.commit();
            assertEquals(AdaptiveNavigationMode.DRAWER, shell.activeMode().peek());
        }
    }
}
