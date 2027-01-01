package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusEventKind;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusPolicy;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusScopeRole;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValueKey;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.TabNavigationMode;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link FocusPolicy}, {@link FocusScopeRole}, {@link TabNavigationMode},
/// and {@link FocusManager#lastPrimaryFocus()} continuity.
@NotNullByDefault
final class FocusPolicyAndScopesTest {
    /// Sample contextual value key representing a workspace command target.
    private static final FocusedValueKey<String> DOCUMENT_KEY = FocusedValueKey.of("document");

    /// Dispatches a primary mouse down/up click at the center of {@code target}.
    private static void clickCenter(HeadlessTestPlatform host, float x, float y) {
        var ui = host.runtime();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                x, y, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
        host.commit();
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                x, y, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
        host.commit();
    }

    /// Clicking a KEYBOARD_ONLY button invokes its action without blurring the active TextInput or clearing FocusedValues.
    @Test void keyboardOnlyPreservesFocusOnPointerButAllowsKeyboard() {
        var clicks = new AtomicInteger();
        var blurs = new AtomicInteger();
        var editor = TextInput.create();
        editor.focusedValue(DOCUMENT_KEY, "doc-1");
        editor.onFocus(e -> {
            if (e.kind() == FocusEventKind.BLUR) blurs.incrementAndGet();
        });
        var toolButton = Button.of("Bold", clicks::incrementAndGet);
        var toolbar = RowWidget.create().gap(4).children(toolButton);
        toolbar.focusScope(FocusScopeConfig.DEFAULT.withFocusPolicy(FocusPolicy.KEYBOARD_ONLY));
        var root = ColumnWidget.create().gap(8).children(editor, toolbar);

        try (var host = HeadlessTestPlatform.create(new Size(320, 160), 1, Color.WHITE)) {
            host.mount(root);
            var fm = host.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD));
            assertEquals("doc-1", fm.focusedValues().get(DOCUMENT_KEY));

            var btnBounds = Objects.requireNonNull(host.runtime().lastHitTestSnapshot().entry(toolButton, null)).worldBounds();
            clickCenter(host, btnBounds.centerX(), btnBounds.centerY());
            assertEquals(1, clicks.get());
            assertEquals(0, blurs.get());
            assertEquals(new FocusTarget(editor), fm.currentFocus());
            assertEquals("doc-1", fm.focusedValues().get(DOCUMENT_KEY));

            // Pressing Tab focuses the KEYBOARD_ONLY button normally.
            host.pressKey(PhysicalKey.TAB, 0, null);
            assertEquals(new FocusTarget(toolButton), fm.currentFocus());
        }
    }

    /// A STANDARD control nested inside a KEYBOARD_ONLY container still acquires focus on click.
    @Test void localStandardPolicyOverridesKeyboardOnlyAncestor() {
        var editor = TextInput.create();
        var search = TextInput.create();
        search.focusPolicy(FocusPolicy.STANDARD);
        var row = RowWidget.create().gap(4).children(Button.of("Action", () -> {}), search);
        var toolbar = BoxWidget.create().child(row).style(s -> s.paddingInline(16f));
        toolbar.hitTestPolicy(org.glavo.oruto.core.input.HitTestPolicy.OPAQUE);
        toolbar.focusScope(FocusScopeConfig.toolbar());

        try (var host = HeadlessTestPlatform.create(new Size(420, 160), 1, Color.WHITE)) {
            host.mount(ColumnWidget.create().gap(8).children(editor, toolbar));
            var fm = host.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD));

            // Clicking padding inside the auxiliary KEYBOARD_ONLY toolbar must not clear editor focus.
            var barBounds = Objects.requireNonNull(toolbar.layoutGeometry()).logicalBounds();
            clickCenter(host, barBounds.maxX() - 4f, barBounds.centerY());
            assertEquals(new FocusTarget(editor), fm.currentFocus());

            // Clicking the explicit STANDARD search input transfers focus cleanly.
            var searchBounds = Objects.requireNonNull(host.runtime().lastHitTestSnapshot().entry(search, null)).worldBounds();
            clickCenter(host, searchBounds.centerX(), searchBounds.centerY());
            assertEquals(new FocusTarget(search), fm.currentFocus());
        }
    }

    /// NEVER_ACTIVATE rejects all focus origins, omits itself from traversal, and preserves focus on click.
    @Test void neverActivateRejectsAllFocusAndPreservesExistingFocus() {
        var clicks = new AtomicInteger();
        var inputA = TextInput.create();
        var dead = Button.of("Static", clicks::incrementAndGet);
        dead.focusPolicy(FocusPolicy.NEVER_ACTIVATE);
        var inputB = TextInput.create();

        try (var host = HeadlessTestPlatform.create(new Size(320, 160), 1, Color.WHITE)) {
            host.mount(ColumnWidget.create().gap(8).children(inputA, dead, inputB));
            var fm = host.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(inputA), FocusOrigin.KEYBOARD));

            for (var origin : FocusOrigin.values()) {
                assertFalse(fm.requestFocus(new FocusTarget(dead), origin));
            }
            assertEquals(new FocusTarget(inputA), fm.currentFocus());

            var deadBounds = Objects.requireNonNull(host.runtime().lastHitTestSnapshot().entry(dead, null)).worldBounds();
            clickCenter(host, deadBounds.centerX(), deadBounds.centerY());
            assertEquals(1, clicks.get());
            assertEquals(new FocusTarget(inputA), fm.currentFocus());

            assertTrue(fm.moveFocusNext(FocusOrigin.KEYBOARD));
            assertEquals(new FocusTarget(inputB), fm.currentFocus());
            assertTrue(fm.moveFocusDirection(FocusDirection.UP, FocusOrigin.KEYBOARD));
            assertEquals(new FocusTarget(inputA), fm.currentFocus());
        }
    }

    /// Auxiliary scopes preserve lastPrimaryFocus, merge fallback FocusedValues, and restore safely.
    @Test void auxiliaryScopePreservesLastPrimaryFocusAndFocusedValues() {
        var editor = TextInput.create();
        editor.focusedValue(DOCUMENT_KEY, "workspace-doc");
        editor.focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Type"),
                GamepadHint.of(UINavigationAction.PAGE_NEXT, "Next Page")));
        var auxButton = Button.of("Format", () -> {});
        auxButton.focusedValue(FocusedValues.GAMEPAD_HINTS, List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Run")));
        var auxBar = RowWidget.create().gap(4).children(auxButton);
        auxBar.focusScope(FocusScopeConfig.auxiliaryPane());
        var root = ColumnWidget.create().gap(8).children(editor, auxBar);

        try (var host = HeadlessTestPlatform.create(new Size(360, 180), 1, Color.WHITE)) {
            host.mount(root);
            var fm = host.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD));
            assertEquals(new FocusTarget(editor), fm.lastPrimaryFocus());

            // Moving focus into the AUXILIARY scope retains lastPrimaryFocus and merges missing keys.
            assertTrue(fm.requestFocus(new FocusTarget(auxButton), FocusOrigin.KEYBOARD));
            assertEquals(new FocusTarget(auxButton), fm.currentFocus());
            assertEquals(new FocusTarget(editor), fm.lastPrimaryFocus());
            assertEquals("workspace-doc", fm.focusedValues().get(DOCUMENT_KEY));
            var hints = Objects.requireNonNull(fm.focusedValues().get(FocusedValues.GAMEPAD_HINTS));
            assertEquals("Run", hints.stream().filter(h -> h.trigger().equals(
                    org.glavo.oruto.core.focus.PromptTrigger.of(UINavigationAction.CONFIRM))).findFirst().orElseThrow().label());
            assertTrue(hints.stream().anyMatch(h -> h.trigger().equals(
                    org.glavo.oruto.core.focus.PromptTrigger.of(UINavigationAction.PAGE_NEXT))));

            assertTrue(fm.restorePrimaryFocus());
            assertEquals(new FocusTarget(editor), fm.currentFocus());

            // Clicking empty canvas outside any auxiliary scope clears both currentFocus and lastPrimaryFocus.
            clickCenter(host, 350f, 170f);
            assertNull(fm.currentFocus());
            assertNull(fm.lastPrimaryFocus());
            assertNull(fm.focusedValues().get(DOCUMENT_KEY));

            // Re-focus and unmount the primary editor: lastPrimaryFocus must be pruned cleanly.
            assertTrue(fm.requestFocus(new FocusTarget(editor), FocusOrigin.KEYBOARD));
            assertTrue(fm.requestFocus(new FocusTarget(auxButton), FocusOrigin.KEYBOARD));
            root.children(auxBar);
            host.commit();
            assertNull(fm.lastPrimaryFocus());
            assertNull(fm.focusedValues().get(DOCUMENT_KEY));
            assertFalse(fm.restorePrimaryFocus(FocusOrigin.KEYBOARD));
        }
    }

    /// TabNavigationMode.ONCE exposes a single tab stop with focus memory and arrow-key navigation inside.
    @Test void tabNavigationOnceAndNoneBehaveCorrectly() {
        var inputA = TextInput.create();
        var btn1 = Button.of("One", () -> {});
        var btn2 = Button.of("Two", () -> {});
        var btn3 = Button.of("Three", () -> {});
        var toolbar = RowWidget.create().gap(8).children(btn1, btn2, btn3);
        toolbar.focusScope(FocusScopeConfig.tabOnce());
        var skippedBtn = Button.of("Skipped", () -> {});
        var skippedBox = BoxWidget.create().child(skippedBtn);
        skippedBox.focusScope(FocusScopeConfig.DEFAULT.withTabNavigation(TabNavigationMode.NONE));
        var inputB = TextInput.create();

        try (var host = HeadlessTestPlatform.create(new Size(480, 220), 1, Color.WHITE)) {
            host.mount(ColumnWidget.create().gap(8).children(inputA, toolbar, skippedBox, inputB));
            var fm = host.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(inputA), FocusOrigin.KEYBOARD));

            // Tab enters the ONCE toolbar at btn1.
            host.pressKey(PhysicalKey.TAB, 0, null);
            assertEquals(new FocusTarget(btn1), fm.currentFocus());

            // Right arrow moves inside the toolbar to btn2.
            host.pressKey(PhysicalKey.RIGHT, 0, null);
            assertEquals(new FocusTarget(btn2), fm.currentFocus());

            // Next Tab exits the entire toolbar (skipping btn3 and TabNavigationMode.NONE subtree) to inputB.
            host.pressKey(PhysicalKey.TAB, 0, null);
            assertEquals(new FocusTarget(inputB), fm.currentFocus());

            // Shift+Tab re-enters the ONCE toolbar directly at remembered btn2.
            host.pressKey(PhysicalKey.TAB, org.glavo.oruto.core.input.KeyEvent.SHIFT, null);
            assertEquals(new FocusTarget(btn2), fm.currentFocus());

            // Another Shift+Tab exits back to inputA.
            host.pressKey(PhysicalKey.TAB, org.glavo.oruto.core.input.KeyEvent.SHIFT, null);
            assertEquals(new FocusTarget(inputA), fm.currentFocus());

            // Pointer click still focuses a STANDARD control inside a TabNavigationMode.NONE container.
            var skippedBounds = Objects.requireNonNull(host.runtime().lastHitTestSnapshot().entry(skippedBtn, null)).worldBounds();
            clickCenter(host, skippedBounds.centerX(), skippedBounds.centerY());
            assertEquals(new FocusTarget(skippedBtn), fm.currentFocus());
        }
    }
}
