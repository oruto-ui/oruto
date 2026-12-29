package org.glavo.oruto.theme.material3.tests;

import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.tests.PartStyleChecks;
import org.jetbrains.annotations.NotNullByDefault;

/// Runs the shared widget part-style parity suite against `Material3Theme`.
@NotNullByDefault
final class Material3PartStyleParityTest extends PartStyleChecks {
    /// Supplies the baseline MD3 light theme for parity assertions.
    @Override
    protected Theme theme() {
        return Material3Theme.light();
    }
}
