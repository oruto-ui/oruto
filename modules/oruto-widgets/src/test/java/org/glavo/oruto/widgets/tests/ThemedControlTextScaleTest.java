package org.glavo.oruto.widgets.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies themed controls scale label measurements when {@link Environment#TEXT_SCALE} changes.
@NotNullByDefault
final class ThemedControlTextScaleTest {
    /// ActionButton preferred width grows when TEXT_SCALE increases.
    @Test void actionButtonScalesWithTextScale() {
        var baseEnv = Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
        var button = ActionButtonWidget.of("Save changes");
        var provider = new EnvironmentProvider(baseEnv, ColumnWidget.create().children(button));
        var ui = HeadlessTestPlatform.create(new Size(480, 240), 1f, Color.WHITE);
        ui.runtime().mount(provider, baseEnv);
        ui.runtime().commitFrame(1L);
        float w1 = Objects.requireNonNull(button.layoutGeometry()).logicalBounds().width();

        provider.setOverrides(baseEnv.with(Environment.TEXT_SCALE, 1.5f));
        ui.runtime().commitFrame(2L);
        float w2 = Objects.requireNonNull(button.layoutGeometry()).logicalBounds().width();

        assertTrue(w2 > w1, "ActionButton width should grow under TEXT_SCALE=1.5: " + w1 + " -> " + w2);
    }
}
