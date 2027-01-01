package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticNode;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.ToggleState;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies clickable, combinedClickable, toggleable, triStateToggleable, selectable, and slot-recycle directives.
@NotNullByDefault
final class InteractiveDirectivesTest {
    /// Creates a baseline environment with in-memory fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Clickable handles pointer, Enter/Space, gamepad CONFIRM, semantic CLICK, and dynamic enabled signal.
    @Test
    void clickableAllInputModalitiesAndDynamicEnabled() {
        var clicks = new AtomicInteger();
        var enabled = Signal.ofBoolean(true);
        var box = BoxWidget.create().size(120, 40).child(TextWidget.of("Save"));
        box.testTag("save").use(WidgetDirectives.clickable(enabled, SemanticRole.BUTTON, "Save changes", clicks::incrementAndGet));

        try (var h = HeadlessTestPlatform.create(new Size(200, 100), 1f, Color.WHITE)) {
            h.mount(box, env());
            assertEquals(0, h.runtime().activeTickers());
            SemanticNode node = h.requireByTestTag("save");
            assertEquals(SemanticRole.BUTTON, node.role());
            assertEquals("Save", node.name());
            assertEquals("Save changes", node.description());
            assertTrue(node.actions().contains(SemanticAction.CLICK));

            h.click(30f, 20f);
            assertEquals(1, clicks.get());

            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(box), true));
            h.pressKey(PhysicalKey.ENTER, 0, null);
            assertEquals(2, clicks.get());
            h.pressKey(PhysicalKey.SPACE, 0, null);
            assertEquals(3, clicks.get());

            h.sendNavigation(UINavigationAction.CONFIRM);
            assertEquals(4, clicks.get());

            assertEquals(ActionDispatchStatus.EXECUTED, h.performAction(node, SemanticAction.CLICK));
            assertEquals(5, clicks.get());

            enabled.set(false);
            h.commit();
            h.click(30f, 20f);
            h.pressKey(PhysicalKey.ENTER, 0, null);
            assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED,
                    h.performAction(h.requireByTestTag("save"), SemanticAction.CLICK));
            assertEquals(5, clicks.get());
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// CombinedClickable distinguishes single click, long click via virtual clock, and double click.
    @Test
    void combinedClickableHandlesLongAndDoubleClick() {
        var clicks = new AtomicInteger();
        var longClicks = new AtomicInteger();
        var doubleClicks = new AtomicInteger();
        var target = BoxWidget.create().size(120, 48);
        target.testTag("combo").use(WidgetDirectives.combinedClickable(
                clicks::incrementAndGet, longClicks::incrementAndGet, doubleClicks::incrementAndGet));

        try (var h = HeadlessTestPlatform.create(new Size(200, 100), 1f, Color.WHITE)) {
            h.mount(target, env());
            SemanticNode node = h.requireByTestTag("combo");
            assertTrue(node.actions().contains(SemanticAction.CLICK));
            assertTrue(node.actions().contains(SemanticAction.LONG_CLICK));

            // Semantic long-click executes directly.
            assertEquals(ActionDispatchStatus.EXECUTED, h.performAction(node, SemanticAction.LONG_CLICK));
            assertEquals(1, longClicks.get());

            // Pointer hold triggers long-press deadline and suppresses click on release.
            var hits = h.runtime().lastHitTestSnapshot();
            assertNotNull(hits);
            h.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.TOUCH, PointerAction.DOWN,
                    30f, 20f, h.nowNanos(), hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            h.advanceTime(Duration.ofMillis(700));
            assertEquals(2, longClicks.get());
            h.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.TOUCH, PointerAction.UP,
                    30f, 20f, h.nowNanos(), hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            assertEquals(0, clicks.get());

            // Double click fires onDoubleClick cleanly.
            h.advanceTime(Duration.ofSeconds(1));
            h.click(30f, 20f);
            assertEquals(1, clicks.get());
            h.advanceTime(Duration.ofMillis(50));
            h.click(30f, 20f);
            assertEquals(1, doubleClicks.get());
            assertEquals(0, h.runtime().activeTickers());
        }
    }

    /// Toggleable, triStateToggleable, and selectable synchronize semantic flags reactively.
    @Test
    void toggleableTriStateAndSelectableFlags() {
        var checked = Signal.ofBoolean(false);
        var tri = Signal.of(ToggleState.INDETERMINATE);
        var selected = Signal.ofBoolean(false);

        var checkBox = BoxWidget.create().size(120, 32).child(TextWidget.of("Accept"));
        checkBox.testTag("chk").use(WidgetDirectives.toggleable(checked, checked::set));

        var triBox = BoxWidget.create().size(120, 32).child(TextWidget.of("All"));
        triBox.testTag("tri").use(WidgetDirectives.triStateToggleable(tri, () ->
                tri.set(tri.peek() == ToggleState.ON ? ToggleState.OFF : ToggleState.ON)));

        var selBox = BoxWidget.create().size(120, 32).child(TextWidget.of("Item"));
        selBox.testTag("sel").use(WidgetDirectives.selectable(selected, () -> selected.set(true)));

        try (var h = HeadlessTestPlatform.create(new Size(200, 160), 1f, Color.WHITE)) {
            h.mount(ColumnWidget.create().children(checkBox, triBox, selBox), env());

            var chkNode = h.requireByTestTag("chk");
            assertEquals(SemanticRole.CHECKBOX, chkNode.role());
            assertFalse(chkNode.hasFlag(SemanticFlag.CHECKED));
            h.performAction(chkNode, SemanticAction.CLICK);
            assertTrue(checked.peek());
            assertTrue(h.requireByTestTag("chk").hasFlag(SemanticFlag.CHECKED));

            var triNode = h.requireByTestTag("tri");
            assertTrue(triNode.hasFlag(SemanticFlag.MIXED));
            h.performAction(triNode, SemanticAction.CLICK);
            assertFalse(h.requireByTestTag("tri").hasFlag(SemanticFlag.MIXED));
            assertTrue(h.requireByTestTag("tri").hasFlag(SemanticFlag.CHECKED));

            var selNode = h.requireByTestTag("sel");
            assertFalse(selNode.hasFlag(SemanticFlag.SELECTED));
            h.performAction(selNode, SemanticAction.CLICK);
            assertTrue(h.requireByTestTag("sel").hasFlag(SemanticFlag.SELECTED));
        }
    }

    /// Recycling a VirtualListWidget row clears stale pressed and hovered states via onSlotRecycle.
    @Test
    void virtualListSlotRecycleClearsPressedAndHoveredState() {
        var items = Signal.of(List.of("a", "b", "c", "d", "e", "f", "g", "h"));
        var list = new VirtualListWidget<>(
                items,
                s -> s,
                (row, _) -> {
                    var box = BoxWidget.create().size(180, 40).child(TextWidget.bind(row::get));
                    box.use(WidgetDirectives.clickable(() -> {}));
                    return box;
                },
                40f);

        try (var h = HeadlessTestPlatform.create(new Size(200, 80), 1f, Color.WHITE)) {
            h.mount(list, env());
            Widget firstRow = list.realizedItem(0);
            assertNotNull(firstRow);
            firstRow.setPseudoState(PseudoState.PRESSED, true);
            firstRow.setPseudoState(PseudoState.HOVERED, true);
            assertTrue((firstRow.pseudoStateMask() & PseudoState.PRESSED.mask()) != 0);

            // Scroll far enough to recycle row 0 into a new index, triggering recycleSlot().
            list.scrollTo(200.0);
            h.commit();
            h.commit();
            assertEquals(0, firstRow.pseudoStateMask() & (PseudoState.PRESSED.mask() | PseudoState.HOVERED.mask()));
        }
    }
}
