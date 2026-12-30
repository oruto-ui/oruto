package org.glavo.oruto.theme.fluent2.tests;

import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2Themes;
import org.glavo.oruto.widgets.tests.PartStyleChecks;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies Fluent 2 skins against the shared control part pixel parity suite.
@NotNullByDefault
final class WidgetPartStyleTest extends PartStyleChecks {
    /// Selects the light Fluent 2 theme for reproducible rendering.
    @Override protected Theme theme() {
        return Fluent2Themes.light();
    }
}
