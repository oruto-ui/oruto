package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.widgets.theme.Themes;
import org.glavo.oruto.widgets.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies the installed skins with the shared control part pixel checks.
@NotNullByDefault
final class WidgetPartStyleTest extends PartStyleChecks {
    /// Selects the light palette for reproducible rendering.
    @Override protected Theme theme() {
        return Themes.light();
    }
}
