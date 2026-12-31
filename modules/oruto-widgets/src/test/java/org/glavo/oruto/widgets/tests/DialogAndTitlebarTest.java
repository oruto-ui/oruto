package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.TitlebarWidget;
import org.glavo.oruto.theme.PlatformEtiquette;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies modal and native geometry against published semantics.
@NotNullByDefault
class DialogAndTitlebarTest {
    /// Headless caption contract with a nondefault inset.
    @NotNullByDefault
    private static final class Caption implements TitlebarCapability {
        /// Active policy.
        private TitlebarMode mode = TitlebarMode.SYSTEM;
        /// Installed hit resolver.
        private @Nullable BiFunction<Float, Float, NonClientHitRegion> handler;

        /// Commands received from client-drawn buttons.
        private final List<NonClientHitRegion> commands = new ArrayList<>();

        /// Records button activations in order.
        @Override public void activateCaptionButton(NonClientHitRegion button) { commands.add(button); }

        /// Records mode transitions.
        @Override public void setTitlebarMode(TitlebarMode mode) { this.mode = mode; }

        /// Reads the active mode.
        @Override public TitlebarMode titlebarMode() { return mode; }

        /// Tracks binding and disposal.
        @Override public void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler) {
            this.handler = handler;
        }

        /// Reserves 50 dp for each button.
        @Override public Rect captionControlsInset() { return new Rect(490, 0, 150, 40); }
    }

    /// Native hit regions follow the actual slot bounds and host conventions.
    @Test void titlebar() {
        for (var platform : List.of(PlatformEtiquette.WINDOWS_LINUX, PlatformEtiquette.MACOS)) {
            var adapter = new Caption();
            try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1.25f, Color.WHITE)) {
                var bar = TitlebarWidget.of("Test").bind(adapter).leading(ActionButtonWidget.of("Tools"));
                h.mount(ColumnWidget.create().children(bar), Environment.empty().with(PlatformEtiquette.KEY, platform));
                assertEquals(TitlebarMode.MERGED, adapter.mode);
                var handler = requireNonNull(adapter.handler);
                var max = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize")).bounds();
                var tools = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Tools")).bounds();
                assertEquals(50f, max.width(), 1f);
                assertEquals(platform.windowControlsOnRight(), max.centerX() > tools.centerX());
                assertEquals(NonClientHitRegion.MAXIMIZE_BUTTON, handler.apply(max.centerX(), max.centerY()));
                assertEquals(NonClientHitRegion.CLIENT, handler.apply(tools.centerX(), tools.centerY()));
                assertEquals(NonClientHitRegion.DRAG_AREA, handler.apply(320f, max.centerY()));
            }
            assertNull(adapter.handler);
            assertEquals(TitlebarMode.SYSTEM, adapter.mode);
        }
    }

    /// Both pointer and semantic activations use the host unless the application overrides a command.
    @Test void titlebarCommands() {
        var adapter = new Caption();
        var closes = new AtomicInteger();
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            var bar = TitlebarWidget.of("Test").bind(adapter).onClose(closes::incrementAndGet);
            h.mount(ColumnWidget.create().children(bar), Environment.empty().with(PlatformEtiquette.KEY, PlatformEtiquette.MACOS));
            h.click(requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Minimize")));
            h.performAction(requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize")), SemanticAction.CLICK);
            h.click(requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Close")));
            assertEquals(List.of(NonClientHitRegion.MINIMIZE_BUTTON, NonClientHitRegion.MAXIMIZE_BUTTON), adapter.commands);
            assertEquals(1, closes.get());
        }
    }

    /// The previous mount regains focus only after removal of the barrier.
    @Test void modal() {
        for (var platform : List.of(PlatformEtiquette.WINDOWS_LINUX, PlatformEtiquette.MACOS)) {
            var allowed = new AtomicBoolean(false);
            var clicks = new AtomicInteger();
            var dialog = DialogWidget.of("Delete", BoxWidget.create().size(100, 24)).onCloseRequest(allowed::get);
            var trigger = ActionButtonWidget.of("Launch", () -> {
                clicks.incrementAndGet();
                dialog.open();
            });
            try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
                h.mount(StackWidget.create().children(trigger, dialog), Environment.empty().with(PlatformEtiquette.KEY, platform));
                var launch = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Launch"));
                h.click(launch);
                var modal = requireNonNull(h.findByRoleAndName(SemanticRole.DIALOG, "Delete"));
                assertTrue(modal.hasFlag(SemanticFlag.MODAL));
                var affirmative = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "OK"));
                var cancel = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Cancel"));
                assertEquals(platform.confirmButtonFirst(), affirmative.bounds().centerX() < cancel.bounds().centerX());
                h.click(launch.bounds().centerX(), launch.bounds().centerY());
                assertEquals(1, clicks.get());
                assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED, h.performAction(launch, SemanticAction.CLICK));
                var manager = h.runtime().focusManager();
                var first = requireNonNull(manager.currentFocus());
                h.pressKey(PhysicalKey.TAB, KeyEvent.SHIFT, null);
                assertNotEquals(first, manager.currentFocus());
                assertNotSame(trigger, requireNonNull(manager.currentFocus()).widget());
                h.pressKey(PhysicalKey.TAB, 0, null);
                assertEquals(first, manager.currentFocus());
                h.pressKey(PhysicalKey.ESCAPE, 0, null);
                assertTrue(dialog.isOpen());
                allowed.set(true);
                h.pressKey(PhysicalKey.ESCAPE, 0, null);
                assertFalse(dialog.isOpen());
                assertSame(trigger, requireNonNull(manager.currentFocus()).widget());
                h.click(launch);
                assertTrue(dialog.isOpen());
                h.click(requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "OK")));
                assertFalse(dialog.isOpen());
            }
        }
    }

    /// Dialog buttons align to the trailing edge of the card and titlebar window buttons use neutral primary ink.
    @Test void dialogAlignmentAndTitlebarNeutralVariant() {
        var dialog = DialogWidget.of("Confirm", BoxWidget.create().size(200, 20));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(StackWidget.create().children(dialog));
            h.runtime().runEventBatch(dialog::open);
            h.commit();
            var ok = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "OK"));
            var cancel = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Cancel"));
            // Card is 400px wide centered in 640px (120..520) with 24px inline padding and 1px border (right ~495).
            float trailing = Math.max(ok.bounds().maxX(), cancel.bounds().maxX());
            assertTrue(trailing > 490f && trailing <= 496f, "Expected trailing edge near 495, got " + trailing);
        }
        var bar = TitlebarWidget.of("Studio");
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(ColumnWidget.create().children(bar));
            var closeNode = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Close"));
            assertTrue(closeNode.bounds().height() >= 40f);
            assertEquals(org.glavo.oruto.theme.ControlVariant.PRIMARY,
                    findCloseButton(bar).variant());
        }
    }

    /// Locates the mounted close ActionButton inside a titlebar for variant verification.
    private static ActionButtonWidget findCloseButton(org.glavo.oruto.core.component.Widget root) {
        if (root instanceof ActionButtonWidget button && "Close".equals(button.semanticName())) return button;
        for (var child : root.children()) {
            try {
                return findCloseButton(child);
            } catch (IllegalStateException ignored) {
                // Keep searching sibling subtrees.
            }
        }
        throw new IllegalStateException("Close button not found");
    }

    /// Clicking non-focusable dialog body content keeps Escape working, and Titlebar.maximized updates live.
    @Test void clickingDialogBodyKeepsEscapeWorkingAndTitlebarMaximizedLive() {
        var dialog = DialogWidget.of("Inspect", BoxWidget.create().size(180, 40));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(StackWidget.create().children(dialog));
            h.runtime().runEventBatch(dialog::open);
            h.commit();
            assertTrue(dialog.isOpen());
            // Click in the non-focusable upper heading area of the centered dialog card.
            h.click(320, 130);
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertFalse(dialog.isOpen());
        }
        var bar = TitlebarWidget.of("Studio");
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(ColumnWidget.create().children(bar));
            assertNotNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize"));
            h.runtime().runEventBatch(() -> bar.maximized(true));
            h.commit();
            assertNotNull(h.findByRoleAndName(SemanticRole.BUTTON, "Restore"));
        }
    }

    /// Titlebar and open Dialog observe live Environment.HIGH_CONTRAST changes, and Dialog preserves subpart focus ring.
    @Test void liveHighContrastAndSubpartFocusRing() {
        var env = Environment.empty().with(org.glavo.oruto.theme.Theme.KEY, org.glavo.oruto.theme.Themes.light())
                .with(Environment.HIGH_CONTRAST, false);
        var provider = new org.glavo.oruto.core.component.EnvironmentProvider(
                Environment.empty().with(Environment.HIGH_CONTRAST, false),
                TitlebarWidget.of("Live"));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(ColumnWidget.create().children(provider), env);
            var barRoot = provider.children().getFirst().children().getFirst();
            assertEquals(org.glavo.oruto.scene.Brush.solid(org.glavo.oruto.theme.Themes.light().palette().surface()),
                    barRoot.presented(org.glavo.oruto.core.style.StyleKey.BACKGROUND));
            h.runtime().runEventBatch(() -> provider.setOverrides(Environment.empty().with(Environment.HIGH_CONTRAST, true)));
            h.commit();
            assertEquals(org.glavo.oruto.scene.Brush.solid(Color.BLACK),
                    barRoot.presented(org.glavo.oruto.core.style.StyleKey.BACKGROUND));
        }
        var radios = org.glavo.oruto.widgets.RadioGroupWidget.of(List.of(
                new org.glavo.oruto.widgets.RadioOption<>("a", "Alpha", false),
                new org.glavo.oruto.widgets.RadioOption<>("b", "Beta", false)), "a");
        var dialog = DialogWidget.of("Alert", BoxWidget.create().size(120, 20));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(StackWidget.create().children(radios, dialog));
            h.pressKey(PhysicalKey.TAB, 0, null);
            var before = requireNonNull(h.runtime().focusManager().currentFocus());
            assertNotNull(before.partId());
            h.runtime().runEventBatch(dialog::open);
            h.commit();
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertEquals(before, h.runtime().focusManager().currentFocus());
            assertTrue((radios.partPseudoStateMask(before.partId())
                    & org.glavo.oruto.core.style.PseudoState.FOCUS_VISIBLE.mask()) != 0);
        }
    }

    /// Dialog backdrop click blocks background interaction without stealing focus or closing; Escape honors veto and restores focus.
    @Test void backdropClickIsBlockedAndEscapeDismissesViaModalWidget() {
        var allowed = new AtomicBoolean(false);
        var triggerClicks = new AtomicInteger();
        var dialog = DialogWidget.of("Archive", BoxWidget.create().size(180, 40)).onCloseRequest(allowed::get);
        var trigger = ActionButtonWidget.of("Open", () -> {
            triggerClicks.incrementAndGet();
            dialog.open();
        });
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(StackWidget.create().children(trigger, dialog));
            var openButton = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Open"));
            h.click(openButton);
            assertTrue(dialog.isOpen());
            assertEquals(1, triggerClicks.get());
            var insideFocus = requireNonNull(h.runtime().focusManager().currentFocus());
            assertNotSame(trigger, insideFocus.widget());

            // Clicking the composed ModalWidget scrim barrier is blocked and keeps dialog focus intact.
            h.click(20f, 20f);
            assertTrue(dialog.isOpen(), "Dialog backdrop click must not dismiss");
            assertEquals(insideFocus, h.runtime().focusManager().currentFocus());

            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertTrue(dialog.isOpen(), "Vetoed Escape must keep dialog open");

            allowed.set(true);
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertFalse(dialog.isOpen(), "Allowed Escape must dismiss dialog");
            assertSame(trigger, requireNonNull(h.runtime().focusManager().currentFocus()).widget());
        }
    }
}
