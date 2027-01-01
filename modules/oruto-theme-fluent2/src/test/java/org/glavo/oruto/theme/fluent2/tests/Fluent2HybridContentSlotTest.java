package org.glavo.oruto.theme.fluent2.tests;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.tests.Fluent2TestFonts;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Fluent 2 skins support hybrid content slots for buttons, tabs, and menus.
@NotNullByDefault
final class Fluent2HybridContentSlotTest {
    /// Creates an environment with bundled test fonts and the Fluent 2 light theme.
    private static Environment fluentEnv() {
        return Environment.empty()
                .with(TextWidget.FONTS, Fluent2TestFonts.chain())
                .with(Theme.KEY, Fluent2Theme.light());
    }

    /// Hybrid ActionButton inherits Fluent 2 onAccent ink and clips content to Fluent 2's 4dp radius.
    @Test
    void actionButtonTabAndMenuCustomContentUnderFluent2() {
        var clicks = new AtomicInteger();
        var btnText = TextWidget.of("Apply");
        var button = ActionButtonWidget.ofContent(btnText, clicks::incrementAndGet)
                .variant(ControlVariant.ACCENT)
                .controlStyle(ControlStyle.FILL);

        var tabHeader = TextWidget.of("Files");
        var tabs = TabsWidget.of(List.of(
                TabItem.ofHeader("files", "Files", () -> tabHeader, () -> Text.of("Files body")),
                TabItem.of("logs", "Logs", () -> Text.of("Logs body"))), "logs");

        var menuClicks = new AtomicInteger();
        var menuRow = TextWidget.of("Open Settings");
        var menu = MenuWidget.of("Menu", List.of(
                MenuItem.ofContent("Open Settings", () -> menuRow, menuClicks::incrementAndGet),
                MenuItem.of("Quit", () -> {})));

        var root = FlexWidget.create(FlexDirection.BLOCK).children(button, tabs, menu);
        try (var app = HeadlessTestPlatform.create(new Size(420, 280), 1f, Color.WHITE)) {
            app.mount(root, fluentEnv());
            assertEquals(Fluent2Theme.light().palette().onAccent(), btnText.presented(StyleKey.FOREGROUND));
            var clip = button.contentClipShape(
                    requireNonNull(button.layoutGeometry()).snappedLogicalBounds(), 1f);
            assertInstanceOf(RoundedRectClip.class, clip);
            assertEquals(Fluent2Theme.light().metrics().radiusSm(),
                    ((RoundedRectClip) clip).roundedRect().radii().topLeft());

            var btnBounds = requireNonNull(app.runtime().lastHitTestSnapshot().entry(btnText, null)).worldBounds();
            app.click(btnBounds.centerX(), btnBounds.centerY());
            assertEquals(1, clicks.get());

            var tabBounds = requireNonNull(app.runtime().lastHitTestSnapshot().entry(tabHeader, null)).worldBounds();
            app.click(tabBounds.centerX(), tabBounds.centerY());
            assertEquals("files", tabs.selectedKey());

            menu.open();
            app.commit();
            var menuBounds = requireNonNull(app.runtime().lastHitTestSnapshot().entry(menuRow, null)).worldBounds();
            app.click(menuBounds.centerX(), menuBounds.centerY());
            assertEquals(1, menuClicks.get());
        }
    }
}
