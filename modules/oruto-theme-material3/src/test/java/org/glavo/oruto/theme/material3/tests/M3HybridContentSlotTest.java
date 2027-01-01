package org.glavo.oruto.theme.material3.tests;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeScope;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.icon.IconWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Material Design 3 skins support hybrid content slots and live theme switching.
@NotNullByDefault
final class M3HybridContentSlotTest {
    /// Creates an environment with bundled test fonts and the MD3 light theme.
    private static Environment m3Env() {
        return Environment.empty()
                .with(TextWidget.FONTS, M3TestFonts.chain())
                .with(Theme.KEY, Material3Theme.light());
    }

    /// Hybrid ActionButton inherits MD3 onPrimary ink, updates on ThemeScope switch, and handles press ripple cleanly.
    @Test
    void actionButtonCustomContentAndLiveThemeSwitch() {
        var clicks = new AtomicInteger();
        var label = TextWidget.of("Send");
        var icon = IconWidget.of(StandardIcon.CHECK);
        var button = ActionButtonWidget.ofContent(
                        FlexWidget.create(FlexDirection.INLINE).gap(4f).children(icon, label),
                        clicks::incrementAndGet)
                .variant(ControlVariant.ACCENT)
                .controlStyle(ControlStyle.FILL);
        var theme = Signal.<Theme>of(Material3Theme.light());
        var root = ThemeScope.of(theme, org.glavo.oruto.core.component.WidgetSpec.fromFactory(
                () -> BoxWidget.create().size(240, 100).child(button)));

        try (var app = HeadlessTestPlatform.create(new Size(320, 160), 1f, Color.WHITE)) {
            app.mount(root.materialize(), m3Env());
            assertEquals(Material3Theme.light().palette().onAccent(), label.presented(StyleKey.FOREGROUND));
            assertEquals(Material3Theme.light().palette().onAccent(), icon.presented(StyleKey.FOREGROUND));

            var bounds = requireNonNull(app.runtime().lastHitTestSnapshot().entry(label, null)).worldBounds();
            app.click(bounds.centerX(), bounds.centerY());
            assertEquals(1, clicks.get());

            theme.set(Themes.light());
            app.commit();
            assertEquals(Themes.light().palette().onAccent(), label.presented(StyleKey.FOREGROUND));
            assertNotNull(button.contentSlot());
        }
    }

    /// Hybrid TabItem and MenuItem render and activate cleanly under MD3 skins.
    @Test
    void tabItemAndMenuItemCustomContentUnderM3() {
        var tabHeader = TextWidget.of("Overview");
        var tabs = TabsWidget.of(List.of(
                TabItem.ofHeader("home", "Overview", () -> tabHeader, () -> Text.of("Body")),
                TabItem.of("settings", "Settings", () -> Text.of("Settings"))), "settings");
        var menuClicks = new AtomicInteger();
        var menuRow = TextWidget.of("Rich row");
        var menu = MenuWidget.of("More", List.of(
                MenuItem.ofContent("Rich row", () -> menuRow, menuClicks::incrementAndGet),
                MenuItem.of("Plain", () -> {})));
        var root = FlexWidget.create(FlexDirection.BLOCK).children(tabs, menu);

        try (var app = HeadlessTestPlatform.create(new Size(420, 260), 1f, Color.WHITE)) {
            app.mount(root.materialize(), m3Env());
            var headerBounds = requireNonNull(app.runtime().lastHitTestSnapshot().entry(tabHeader, null)).worldBounds();
            app.click(headerBounds.centerX(), headerBounds.centerY());
            assertEquals("home", tabs.selectedKey());
            assertEquals(Material3Theme.light().palette().accent(), tabHeader.presented(StyleKey.FOREGROUND));

            menu.open();
            app.commit();
            assertEquals(1, menu.children().size());
            var rowBounds = requireNonNull(app.runtime().lastHitTestSnapshot().entry(menuRow, null)).worldBounds();
            app.click(rowBounds.centerX(), rowBounds.centerY());
            assertEquals(1, menuClicks.get());
        }
    }
}
