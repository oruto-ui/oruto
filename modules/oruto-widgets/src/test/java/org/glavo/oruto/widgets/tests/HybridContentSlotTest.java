package org.glavo.oruto.widgets.tests;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.host.AppMenu;
import org.glavo.oruto.spi.host.AppMenuCapability;
import org.glavo.oruto.spi.host.AppMenuItem;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.ContextMenuWidget;
import org.glavo.oruto.widgets.MenuBarMenu;
import org.glavo.oruto.widgets.MenuBarWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.IconWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies zero-allocation leaf fast paths and hybrid content slots on ActionButton, TabItem, and MenuItem.
@NotNullByDefault
final class HybridContentSlotTest {
    /// Creates an environment with bundled test fonts and the Spectrum 2 light theme.
    private static Environment env() {
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Theme.KEY, Themes.light());
    }

    /// Plain text/icon buttons, tabs, and menus retain empty child lists (leaf ControlSkin fast path).
    @Test
    void leafFastPathRemainsEmpty() {
        try (var app = HeadlessTestPlatform.create(new Size(420, 280), 1f, Color.WHITE)) {
            var button = ActionButtonWidget.of("Save", () -> {});
            var tabs = TabsWidget.of(List.of(
                    TabItem.of("a", "Alpha", BoxWidget::create),
                    TabItem.of("b", "Beta", BoxWidget::create)), "a");
            var menu = MenuWidget.of("File", List.of(
                    MenuItem.of("Open", () -> {}),
                    MenuItem.of("Save", () -> {})));
            var root = FlexWidget.create(FlexDirection.BLOCK).children(button, tabs, menu);
            app.mount(root, env());

            assertTrue(button.children().isEmpty());
            assertNull(button.contentSlot());
            assertTrue(tabs.bar().children().isEmpty());
            assertTrue(menu.children().isEmpty());

            menu.open();
            app.commit();
            assertTrue(menu.children().isEmpty());
        }
    }

    /// ActionButton custom content inherits contrasting ink, passes clicks through, and merges semantics.
    @Test
    void actionButtonCustomContentClickForegroundAndSemantics() {
        var clicks = new AtomicInteger();
        var deployText = TextWidget.of("Deploy");
        var icon = IconWidget.of(StandardIcon.CHECK);
        var content = FlexWidget.create(FlexDirection.INLINE)
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(icon, deployText, Badge.of("3", Tone.WARNING).materialize());
        var button = ActionButtonWidget.ofContent(content, clicks::incrementAndGet)
                .variant(ControlVariant.ACCENT)
                .controlStyle(ControlStyle.FILL);
        button.testTag("deploy-btn");

        try (var app = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE)) {
            app.mount(BoxWidget.create().size(240, 80).child(button), env());

            assertFalse(button.children().isEmpty());
            assertNotNull(button.contentSlot());
            assertEquals(Themes.light().palette().onAccent(), deployText.presented(StyleKey.FOREGROUND));
            assertEquals(Themes.light().palette().onAccent(), icon.presented(StyleKey.FOREGROUND));

            var snapshot = requireNonNull(app.runtime().lastHitTestSnapshot());
            var textBounds = requireNonNull(snapshot.entry(deployText, null)).worldBounds();
            app.click(textBounds.centerX(), textBounds.centerY());
            assertEquals(1, clicks.get());

            var node = app.requireByTestTag("deploy-btn");
            assertEquals(SemanticRole.BUTTON, node.role());
            assertEquals("Deploy, 3", node.name());
            app.performAction(node, SemanticAction.CLICK);
            assertEquals(2, clicks.get());

            // Clearing custom content restores the zero-allocation leaf fast path.
            button.content(null);
            app.commit();
            assertTrue(button.children().isEmpty());
            assertNull(button.contentSlot());
        }
    }

    /// Declarative ActionButton.of(accessibleName, spec, onClick) exposes explicit semantic name and click handling.
    @Test
    void actionButtonDeclarativeSpecWithExplicitName() {
        var clicks = new AtomicInteger();
        var spec = ActionButton.of("Deploy count 3",
                Flex.row(Icon.of(StandardIcon.CHECK), Text.of("Deploy"), Badge.of("3")),
                clicks::incrementAndGet);
        try (var app = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE)) {
            app.mount(BoxWidget.create().child(spec), env());
            var node = app.findByRoleAndName(SemanticRole.BUTTON, "Deploy count 3");
            assertNotNull(node);
            app.performAction(node, SemanticAction.CLICK);
            assertEquals(1, clicks.get());
        }
    }

    /// TabItem custom headers allow interactive inner controls, select tab on non-interactive click, and survive reorder.
    @Test
    void tabItemCustomHeaderSelectionMiniButtonAndReorder() {
        var pinClicks = new AtomicInteger();
        var pinButton = IconButtonWidget.of(StandardIcon.PLUS, "Pin", pinClicks::incrementAndGet);
        var headerText = TextWidget.of("App.java");
        var customHeader = FlexWidget.create(FlexDirection.INLINE)
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerText, pinButton);

        var tab1 = TabItem.ofHeader("app", "App.java", () -> customHeader, () -> Text.of("App body"));
        var tab2 = TabItem.of("readme", "README.md", () -> Text.of("Readme body"));
        var items = Signal.of(List.of(tab1, tab2));
        var selected = Signal.of("readme");
        var tabs = TabsWidget.dynamic(items, selected, selected::set);

        try (var app = HeadlessTestPlatform.create(new Size(480, 200), 1f, Color.WHITE)) {
            app.mount(tabs, env());

            var bar = tabs.bar();
            assertEquals(1, bar.children().size());
            var originalWrapper = requireNonNull(bar.headerWidget(0));
            assertSame(customHeader, bar.headerContent("app"));

            var snapshot = requireNonNull(app.runtime().lastHitTestSnapshot());
            var textBounds = requireNonNull(snapshot.entry(headerText, null)).worldBounds();
            app.click(textBounds.centerX(), textBounds.centerY());
            assertEquals("app", selected.get());

            snapshot = requireNonNull(app.runtime().lastHitTestSnapshot());
            var pinBounds = requireNonNull(snapshot.entry(pinButton, null)).worldBounds();
            app.click(pinBounds.centerX(), pinBounds.centerY());
            assertEquals(1, pinClicks.get());

            // Reordering tabs must preserve the mounted header widget identity by key.
            items.set(List.of(tab2, tab1));
            app.commit();
            assertNull(bar.headerWidget(0));
            assertSame(originalWrapper, bar.headerWidget(1));
            assertSame(customHeader, bar.headerContent("app"));
            assertTrue(customHeader.isMounted());
        }
    }

    /// MenuItem custom content lays out inside popup rows alongside shortcuts, activates, and falls back in AppMenu.
    @Test
    void menuItemCustomContentPopupAndNativeFallback() {
        var customRuns = new AtomicInteger();
        var plainRuns = new AtomicInteger();
        var titleText = TextWidget.of("Export PDF");
        var subtitleText = TextWidget.of("Vector multi-page output");
        var customItem = MenuItem.ofContent(
                "Export PDF",
                KeyboardAccelerator.of(PhysicalKey.E, KeyEvent.CTRL),
                () -> FlexWidget.create(FlexDirection.BLOCK).children(titleText, subtitleText),
                customRuns::incrementAndGet);
        var plainItem = MenuItem.of("Close", plainRuns::incrementAndGet);

        var menu = MenuWidget.of("Actions", List.of(customItem, plainItem));
        try (var app = HeadlessTestPlatform.create(new Size(420, 280), 1f, Color.WHITE)) {
            app.mount(BoxWidget.create().child(menu), env());
            assertTrue(menu.children().isEmpty());

            menu.open();
            app.commit();
            assertEquals(1, menu.children().size());
            assertNotNull(titleText.layoutGeometry());
            assertNotNull(subtitleText.layoutGeometry());
            assertTrue(titleText.isMounted());

            var snapshot = requireNonNull(app.runtime().lastHitTestSnapshot());
            var titleBounds = requireNonNull(snapshot.entry(titleText, null)).worldBounds();
            app.click(titleBounds.centerX(), titleBounds.centerY());
            assertEquals(1, customRuns.get());
            assertFalse(menu.isExpanded());
            assertTrue(menu.children().isEmpty());

            // Semantic CLICK also activates the custom menu row cleanly.
            menu.open();
            app.commit();
            var semanticItem = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Export PDF"));
            app.performAction(semanticItem, SemanticAction.CLICK);
            assertEquals(2, customRuns.get());

            // ContextMenuWidget shares the same custom popup rendering path.
            var contextRuns = new AtomicInteger();
            var ctx = new ContextMenuWidget(BoxWidget.create().size(120, 60), List.of(
                    MenuItem.ofContent("Inspect", () -> Text.of("Inspect node"), contextRuns::incrementAndGet)));
            app.mount(ctx, env());
            ctx.menu().open();
            app.commit();
            assertEquals(1, ctx.menu().children().size());
            var ctxItem = requireNonNull(app.findByRoleAndName(SemanticRole.MENU_ITEM, "Inspect"));
            app.performAction(ctxItem, SemanticAction.CLICK);
            assertEquals(1, contextRuns.get());
        }

        // Native OS AppMenu serialization degrades gracefully to accessible label().
        var captured = new AtomicReference<List<AppMenu>>();
        var fakeAppMenu = new AppMenuCapability() {
            @Override
            public void setApplicationMenu(List<AppMenu> menus, java.util.function.Consumer<String> onInvoke) {
                captured.set(menus);
            }

            @Override
            public void clearApplicationMenu() {}
        };
        try (var app = HeadlessTestPlatform.create(new Size(420, 280), 1f, Color.WHITE)) {
            app.mount(MenuBarWidget.of(List.of(new MenuBarMenu("File", List.of(customItem, plainItem)))),
                    env().with(Environment.APP_MENU, fakeAppMenu));
            var menus = requireNonNull(captured.get());
            assertEquals(1, menus.size());
            AppMenuItem first = menus.getFirst().items().getFirst();
            assertEquals("Export PDF", first.label());
            assertFalse(first.shortcut().isEmpty());
        }
    }
}
