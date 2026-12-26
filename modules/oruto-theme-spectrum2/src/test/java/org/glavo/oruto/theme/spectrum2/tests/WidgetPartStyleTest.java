package org.glavo.oruto.theme.spectrum2.tests;

import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.tests.PartStyleChecks;
import org.glavo.oruto.widgets.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Verifies the installed skins with the shared control part pixel checks.
@NotNullByDefault
final class WidgetPartStyleTest extends PartStyleChecks {
    /// Selects the light palette for reproducible rendering.
    @Override protected Theme theme() {
        return Spectrum2Theme.light();
    }
}
