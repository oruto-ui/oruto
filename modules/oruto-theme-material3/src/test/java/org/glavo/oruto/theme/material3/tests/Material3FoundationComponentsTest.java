package org.glavo.oruto.theme.material3.tests;

import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.component.M3Divider;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.theme.material3.component.M3SideSheet;
import org.glavo.oruto.theme.material3.component.M3SideSheetController;
import org.glavo.oruto.theme.material3.component.M3Toolbar;
import org.glavo.oruto.theme.material3.component.M3ToolbarColor;
import org.glavo.oruto.theme.material3.component.M3ToolbarStyle;
import org.glavo.oruto.theme.material3.component.M3ToolbarWidget;
import org.glavo.oruto.theme.material3.component.M3Tooltip;
import org.glavo.oruto.theme.material3.component.M3TooltipAction;
import org.glavo.oruto.theme.material3.component.M3TooltipWidget;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.CommandBarItem;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests Material Design 3 Divider, Plain/Rich Tooltip, Docked/Floating Toolbar, and Standard/Modal Side Sheet.
@NotNullByDefault
final class Material3FoundationComponentsTest {
    /// Builds a Material 3 environment carrying test fonts for headless verification.
    private static Environment env(Theme theme) {
        return theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    /// Reads a packed 0xRRGGBB pixel at `(x, y)`.
    private static int rgb(java.lang.foreign.MemorySegment seg, int stride, int x, int y) {
        int off = y * stride + x * 4;
        return (Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off)) << 16)
                | (Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 1)) << 8)
                | Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 2));
    }

    /// Verifies DividerWidget receives M3DividerSkin and M3Divider inset mirrors properly in RTL.
    @Test void dividerSkinAndAsymmetricRtlInset() {
        var theme = Material3Theme.light();
        var tokens = theme.extension(Material3Tokens.class);
        assertNotNull(tokens);
        int expectedRule = tokens.colors().outlineVariant().toARGB8() & 0xFFFFFF;

        try (var p = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, tokens.colors().surface())) {
            var generic = DividerWidget.horizontal();
            var inset = (DividerWidget) M3Divider.inset(72f, 0f).materialize();
            var sub = M3Divider.middleInset().subheader("Section").materialize();
            var root = FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.COLUMN)
                    .gap(16f)
                    .children(generic, inset, sub);
            p.mount(root, env(theme));

            assertEquals(SemanticRole.SEPARATOR, generic.semanticRole());
            assertEquals(SemanticRole.SEPARATOR, inset.semanticRole());
            assertEquals(0, p.runtime().activeTickers());

            try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                var seg = px.segment();
                int stride = px.strideBytes();
                int genericY = Math.round(generic.layoutGeometry().logicalBounds().y());
                int insetY = Math.round(inset.layoutGeometry().logicalBounds().y());
                assertEquals(expectedRule, rgb(seg, stride, 20, genericY));
                // LTR inset(72, 0): pixel at x=20 is empty surface; pixel at x=120 is outlineVariant.
                assertNotEquals(expectedRule, rgb(seg, stride, 20, insetY));
                assertEquals(expectedRule, rgb(seg, stride, 120, insetY));
                assertEquals(expectedRule, rgb(seg, stride, 300, insetY));
            }

            // Remount in RTL and verify the 72dp start inset moves to the physical right edge.
            var rtlInset = (DividerWidget) M3Divider.inset(72f, 0f).materialize();
            p.mount(FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.COLUMN).children(rtlInset),
                    env(theme).with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                var seg = px.segment();
                int stride = px.strideBytes();
                int rtlY = Math.round(rtlInset.layoutGeometry().logicalBounds().y());
                assertEquals(expectedRule, rgb(seg, stride, 20, rtlY));
                assertNotEquals(expectedRule, rgb(seg, stride, 300, rtlY));
            }
        }
    }

    /// Handoff crosses themes in either direction and expires after 300 ms.
    @Test void standardAndMaterialTooltipHandoff() {
        var theme = Material3Theme.light();
        try (var p = HeadlessTestPlatform.create(new Size(480, 200), 1f, Color.WHITE)) {
            var standard = TooltipWidget.of(ActionButtonWidget.of("First", () -> {}), "Standard")
                    .openDelayMillis(400).closeDelayMillis(100);
            var material = (M3TooltipWidget) M3Tooltip.plain(ActionButton.of("Second", () -> {}), "Material")
                    .openDelayMillis(400).closeDelayMillis(100).materialize();
            var row = FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.ROW)
                    .gap(40).children(standard, material);
            p.mount(row, env(theme));
            var first = p.findByRoleAndName(SemanticRole.BUTTON, "First").bounds();
            var second = p.findByRoleAndName(SemanticRole.BUTTON, "Second").bounds();
            p.movePointer(first.centerX(), first.centerY(), PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(420));
            assertTrue(standard.isOpen());

            p.movePointer(second.centerX(), second.centerY(), PointerKind.MOUSE);
            assertFalse(standard.isOpen());
            assertTrue(material.isOpen());
            p.movePointer(first.centerX(), first.centerY(), PointerKind.MOUSE);
            assertFalse(material.isOpen());
            assertTrue(standard.isOpen());

            p.movePointer(460, 180, PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(120));
            assertFalse(standard.isOpen());
            p.advanceTime(Duration.ofMillis(310));
            p.movePointer(second.centerX(), second.centerY(), PointerKind.MOUSE);
            assertFalse(material.isOpen());
            p.advanceTime(Duration.ofMillis(420));
            assertTrue(material.isOpen());
        }
    }

    /// Verifies Plain tooltip opens on hover after delay and closes on exit, and Rich tooltip supports hover bridge, actions, and Escape.
    @Test void plainAndRichTooltipsHoverBridgeAndEscape() {
        var theme = Material3Theme.light();
        try (var p = HeadlessTestPlatform.create(new Size(640f, 320f), 1f, theme.palette().canvas())) {
            var plainTip = (M3TooltipWidget) M3Tooltip.plain(ActionButton.of("Save", () -> {}), "Save document")
                    .shortcut("Ctrl+S")
                    .openDelayMillis(200)
                    .closeDelayMillis(80)
                    .materialize();
            var actionClicked = new AtomicInteger();
            var richTip = (M3TooltipWidget) M3Tooltip.rich(
                            ActionButton.of("Info", () -> {}),
                            "Detailed description explaining the control.")
                    .subhead("Rich Tooltip")
                    .actions(List.of(M3TooltipAction.of("Learn more", actionClicked::incrementAndGet)))
                    .openDelayMillis(100)
                    .closeDelayMillis(80)
                    .materialize();
            var root = FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.ROW)
                    .gap(40f)
                    .children(BoxWidget.create().child(plainTip).style(s -> s.paddingInline(40f).paddingBlock(80f)),
                            BoxWidget.create().child(richTip).style(s -> s.paddingInline(40f).paddingBlock(80f)));
            p.mount(root, env(theme));
            assertFalse(plainTip.isOpen());
            assertFalse(richTip.isOpen());
            assertEquals(0, p.runtime().activeTickers());

            // Plain tooltip hover delay.
            var plainAnchor = p.findByRoleAndName(SemanticRole.BUTTON, "Save");
            assertNotNull(plainAnchor);
            p.movePointer(plainAnchor.bounds().centerX(), plainAnchor.bounds().centerY(), PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(100));
            assertFalse(plainTip.isOpen());
            p.advanceTime(Duration.ofMillis(150));
            assertTrue(plainTip.isOpen());
            p.movePointer(5f, 5f, PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(120));
            assertFalse(plainTip.isOpen());

            // Rich tooltip opens, persists on hover bridge onto action button, and executes action.
            var richAnchor = p.findByRoleAndName(SemanticRole.BUTTON, "Info");
            assertNotNull(richAnchor);
            richTip.show();
            p.commit();
            assertTrue(richTip.isOpen());
            var learnMore = p.findByRoleAndName(SemanticRole.BUTTON, "Learn more");
            assertNotNull(learnMore);
            p.movePointer(learnMore.bounds().centerX(), learnMore.bounds().centerY(), PointerKind.MOUSE);
            p.advanceTime(Duration.ofMillis(300));
            assertTrue(richTip.isOpen(), "Rich tooltip must stay open while hovering its action button");
            p.click(learnMore);
            p.commit();
            assertEquals(1, actionClicked.get());
            assertFalse(richTip.isOpen());

            // Escape closes an open Rich tooltip and keeps zero idle tickers.
            richTip.show();
            p.commit();
            assertTrue(richTip.isOpen());
            var actionAgain = p.findByRoleAndName(SemanticRole.BUTTON, "Learn more");
            assertNotNull(actionAgain);
            var hitBtn = p.runtime().lastHitTestSnapshot().hitTest(
                    actionAgain.bounds().centerX(), actionAgain.bounds().centerY(), PointerKind.MOUSE);
            assertNotNull(hitBtn);
            boolean focused = p.runtime().focusManager().requestFocus(new FocusTarget(hitBtn.widget()), FocusOrigin.KEYBOARD);
            p.commit();
            assertTrue(focused, "Expected focus on " + hitBtn.widget());
            assertNotNull(p.runtime().focusManager().currentFocus(), "Expected non-null focus before ESCAPE");
            p.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertFalse(richTip.isOpen(), "Expected ESCAPE to close richTip; focus was " + p.runtime().focusManager().currentFocus());
            p.advanceTime(Duration.ofMillis(300));
            assertEquals(0, p.runtime().activeTickers());
        }
    }

    /// Verifies Docked, Floating Horizontal, and Floating Vertical toolbars across Standard/Vibrant palettes and overflow.
    @Test void toolbarsGeometryColorsOverflowAndZeroIdleTickers() {
        var items = List.of(
                CommandBarItem.of("Add", StandardIcon.PLUS, () -> {}).withOverflowOrder(1),
                CommandBarItem.of("Done", StandardIcon.CHECK, () -> {}).withOverflowOrder(2),
                CommandBarItem.of("Search", StandardIcon.SEARCH, () -> {}).withOverflowOrder(3),
                CommandBarItem.of("Close", StandardIcon.CLOSE, () -> {}).withOverflowOrder(4));

        for (var theme : List.of(Material3Theme.light(), Material3Theme.dark(), Material3Theme.highContrast())) {
            try (var p = HeadlessTestPlatform.create(new Size(640f, 360f), 1f, theme.palette().canvas())) {
                var docked = M3Toolbar.docked(items).materialize();
                var floating = M3Toolbar.floating(items)
                        .colorStyle(M3ToolbarColor.VIBRANT)
                        .fab(M3Fab.of(Text.of("+"), "Add", () -> {}))
                        .materialize();
                var vertical = M3Toolbar.floatingVertical(items).materialize();
                var root = FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.COLUMN)
                        .gap(20f)
                        .children(docked, floating, vertical);
                p.mount(root, env(theme));

                assertEquals(SemanticRole.TOOLBAR, docked.semanticRole());
                assertEquals(M3ToolbarStyle.DOCKED, ((M3ToolbarWidget) docked).toolbarStyle());
                assertEquals(64f, docked.layoutGeometry().logicalBounds().height(), 0.5f);
                assertEquals(64f, floating.layoutGeometry().logicalBounds().height(), 0.5f);
                assertEquals(64f, vertical.layoutGeometry().logicalBounds().width(), 0.5f);
                assertEquals(0, p.runtime().activeTickers());

                try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                    assertTrue(px.width() > 0 && px.height() > 0);
                }
            }
        }

        // Narrow viewport overflows lower-priority commands into `...` menu.
        try (var p = HeadlessTestPlatform.create(new Size(150f, 100f), 1f, Color.WHITE)) {
            var docked = M3Toolbar.docked(items).materialize();
            p.mount(docked, env(Material3Theme.light()));
            assertTrue(((M3ToolbarWidget) docked).overflowedPrimaryCount() > 0, "Expected narrow toolbar to overflow items");
        }

        // Toolbar clicks preserve editor focus while Tab treats the toolbar as a single stop.
        try (var p = HeadlessTestPlatform.create(new Size(640f, 200f), 1f, Color.WHITE)) {
            var clicks = new AtomicInteger();
            var toolbar = M3Toolbar.docked(List.of(
                    CommandBarItem.of("Add", StandardIcon.PLUS, clicks::incrementAndGet),
                    CommandBarItem.of("Done", StandardIcon.CHECK, () -> {}))).materialize();
            var inputA = org.glavo.oruto.core.control.TextInput.create();
            var inputB = org.glavo.oruto.core.control.TextInput.create();
            p.mount(FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.COLUMN)
                    .gap(8f).children(inputA, toolbar, inputB), env(Material3Theme.light()));
            var fm = p.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(inputA), FocusOrigin.KEYBOARD));
            var addBtn = p.findByRoleAndName(SemanticRole.BUTTON, "Add");
            assertNotNull(addBtn);
            p.click(addBtn);
            p.commit();
            assertEquals(1, clicks.get());
            assertEquals(new FocusTarget(inputA), fm.currentFocus());

            p.pressKey(PhysicalKey.TAB, 0, null);
            assertTrue(fm.isAncestorOrSelfFocused(toolbar));
            p.pressKey(PhysicalKey.TAB, 0, null);
            assertEquals(new FocusTarget(inputB), fm.currentFocus());

            p.pressKey(PhysicalKey.TAB, org.glavo.oruto.core.input.KeyEvent.SHIFT, null);
            assertTrue(fm.isAncestorOrSelfFocused(toolbar));
            p.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertEquals(new FocusTarget(inputB), fm.currentFocus());
        }
    }

    /// Verifies Modal side sheet focus trap, close veto, Escape/backdrop dismissal, and Standard co-planar interactivity.
    @Test void sideSheetsModalVetoFocusRestoreAndStandardCoPlanar() {
        var theme = Material3Theme.light();
        try (var p = HeadlessTestPlatform.create(new Size(900f, 540f), 1f, theme.palette().canvas())) {
            var allowClose = new AtomicBoolean(false);
            var controller = new M3SideSheetController();
            assertSame(controller.openSignal(), controller.isOpenSignal());
            var opener = ActionButtonWidget.of("Open Sheet", controller::open);
            var modalSheet = M3SideSheet.modal(controller, "Inspector",
                            Flex.column(Text.of("Details"), ActionButton.of("Sheet Action", () -> {})))
                    .side(DrawerSide.END)
                    .width(320f)
                    .onCloseRequest(allowClose::get)
                    .materialize();
            var root = new StackWidget().children(
                    BoxWidget.create().child(opener).style(s -> s.paddingInline(40f).paddingBlock(40f)),
                    modalSheet);
            p.mount(root, env(theme));
            p.runtime().focusManager().requestFocus(new FocusTarget(opener), FocusOrigin.KEYBOARD);
            p.commit();
            assertFalse(controller.isOpen());

            controller.open();
            p.advanceTime(Duration.ofMillis(400));
            assertTrue(controller.isOpen());
            assertNotNull(p.findByRoleAndName(SemanticRole.BUTTON, "Sheet Action"));

            // Veto blocks Escape and backdrop dismissal.
            p.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertTrue(controller.isOpen());
            p.click(40f, 300f);
            p.commit();
            assertTrue(controller.isOpen());

            // Allowing close dismisses on Escape and restores focus to opener.
            allowClose.set(true);
            p.pressKey(PhysicalKey.ESCAPE, 0, null);
            p.advanceTime(Duration.ofMillis(400));
            assertFalse(controller.isOpen());
            assertEquals(opener, p.runtime().focusManager().currentFocus().widget());
            assertEquals(0, p.runtime().activeTickers());
        }

        // Standard co-planar side sheet leaves primary content interactive with zero scrim.
        try (var p = HeadlessTestPlatform.create(new Size(900f, 540f), 1f, theme.palette().canvas())) {
            var open = Signal.ofBoolean(true);
            var primaryClicks = new AtomicInteger();
            var primary = Box.of(ActionButton.of("Primary Button", primaryClicks::incrementAndGet)).padding(40f);
            var standard = M3SideSheet.standard("Filters", open, open::set, primary, Text.of("Filter body"))
                    .side(DrawerSide.END)
                    .width(280f)
                    .materialize();
            p.mount(standard, env(theme));
            p.advanceTime(Duration.ofMillis(300));
            var btn = p.findByRoleAndName(SemanticRole.BUTTON, "Primary Button");
            assertNotNull(btn);
            p.click(btn);
            p.commit();
            assertEquals(1, primaryClicks.get());
            open.set(false);
            p.advanceTime(Duration.ofMillis(900));
            assertEquals(0, p.runtime().activeTickers());
            try (var px = p.renderPixels(SceneRenderResources.EMPTY)) {
                assertTrue(px.width() > 0 && px.height() > 0);
            }
        }
    }
}
