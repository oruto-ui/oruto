package cloud.oruto.widgets.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.semantics.ActionDispatchStatus;
import cloud.oruto.core.semantics.SemanticAction;
import cloud.oruto.core.semantics.SemanticFlag;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.spi.surface.NonClientHitRegion;
import cloud.oruto.spi.surface.TitlebarCapability;
import cloud.oruto.spi.surface.TitlebarMode;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.Dialog;
import cloud.oruto.widgets.Titlebar;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.icon.VectorIcons;
import cloud.oruto.widgets.theme.PlatformEtiquette;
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

    /// All glyphs use cached geometry in the shared view box.
    @Test void icons() {
        for (var icon : StandardIcon.values()) {
            var path = VectorIcons.path(icon);
            assertSame(path, VectorIcons.path(icon));
            assertFalse(path.isEmpty());
            var box = path.controlBounds();
            assertTrue(box.minX() >= 0 && box.minY() >= 0 && box.maxX() <= 16 && box.maxY() <= 16);
        }
    }

    /// Native hit regions follow the actual slot bounds and host conventions.
    @Test void titlebar() {
        for (var platform : List.of(PlatformEtiquette.WINDOWS_LINUX, PlatformEtiquette.MACOS)) {
            var adapter = new Caption();
            try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1.25f, Color.WHITE)) {
                var bar = Titlebar.of("Test").bind(adapter).leading(ActionButton.of("Tools"));
                h.mount(Column.create().children(bar), Environment.empty().with(PlatformEtiquette.KEY, platform));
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

    /// The previous mount regains focus only after removal of the barrier.
    @Test void modal() {
        for (var platform : List.of(PlatformEtiquette.WINDOWS_LINUX, PlatformEtiquette.MACOS)) {
            var allowed = new AtomicBoolean(false);
            var clicks = new AtomicInteger();
            var dialog = Dialog.of("Delete", Box.create().size(100, 24)).onCloseRequest(allowed::get);
            var trigger = ActionButton.of("Launch", () -> {
                clicks.incrementAndGet();
                dialog.open();
            });
            try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
                h.mount(Stack.create().children(trigger, dialog), Environment.empty().with(PlatformEtiquette.KEY, platform));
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
        var dialog = Dialog.of("Confirm", Box.create().size(200, 20));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(Stack.create().children(dialog));
            h.runtime().runEventBatch(dialog::open);
            h.commit();
            var ok = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "OK"));
            var cancel = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Cancel"));
            // Card is 400px wide centered in 640px (120..520) with 24px inline padding and 1px border (right ~495).
            float trailing = Math.max(ok.bounds().maxX(), cancel.bounds().maxX());
            assertTrue(trailing > 490f && trailing <= 496f, "Expected trailing edge near 495, got " + trailing);
        }
        var bar = Titlebar.of("Studio");
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(Column.create().children(bar));
            var closeNode = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Close"));
            assertTrue(closeNode.bounds().height() >= 40f);
            assertEquals(cloud.oruto.widgets.theme.ControlVariant.PRIMARY,
                    findCloseButton(bar).variant());
        }
    }

    /// Locates the mounted close ActionButton inside a titlebar for variant verification.
    private static ActionButton findCloseButton(cloud.oruto.core.component.Widget root) {
        if (root instanceof ActionButton button && "Close".equals(button.semanticName())) return button;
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
        var dialog = Dialog.of("Inspect", Box.create().size(180, 40));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(Stack.create().children(dialog));
            h.runtime().runEventBatch(dialog::open);
            h.commit();
            assertTrue(dialog.isOpen());
            // Click in the non-focusable upper heading area of the centered dialog card.
            h.click(320, 130);
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            assertFalse(dialog.isOpen());
        }
        var bar = Titlebar.of("Studio");
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(Column.create().children(bar));
            assertNotNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize"));
            h.runtime().runEventBatch(() -> bar.maximized(true));
            h.commit();
            assertNotNull(h.findByRoleAndName(SemanticRole.BUTTON, "Restore"));
        }
    }

    /// Titlebar and open Dialog observe live Environment.HIGH_CONTRAST changes, and Dialog preserves subpart focus ring.
    @Test void liveHighContrastAndSubpartFocusRing() {
        var env = Environment.empty().with(cloud.oruto.widgets.theme.Theme.KEY, cloud.oruto.widgets.theme.Themes.light())
                .with(Environment.HIGH_CONTRAST, false);
        var provider = new cloud.oruto.core.component.EnvironmentProvider(
                Environment.empty().with(Environment.HIGH_CONTRAST, false),
                Titlebar.of("Live"));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(Column.create().children(provider), env);
            var barRoot = provider.children().getFirst().children().getFirst();
            assertEquals(cloud.oruto.scene.Brush.solid(cloud.oruto.widgets.theme.Themes.light().palette().surface()),
                    barRoot.presented(cloud.oruto.core.style.StyleKey.BACKGROUND));
            h.runtime().runEventBatch(() -> provider.setOverrides(Environment.empty().with(Environment.HIGH_CONTRAST, true)));
            h.commit();
            assertEquals(cloud.oruto.scene.Brush.solid(Color.BLACK),
                    barRoot.presented(cloud.oruto.core.style.StyleKey.BACKGROUND));
        }
        var radios = cloud.oruto.widgets.RadioGroup.of(List.of(
                new cloud.oruto.widgets.RadioOption<>("a", "Alpha", false),
                new cloud.oruto.widgets.RadioOption<>("b", "Beta", false)), "a");
        var dialog = Dialog.of("Alert", Box.create().size(120, 20));
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            h.mount(Stack.create().children(radios, dialog));
            h.pressKey(PhysicalKey.TAB, 0, null);
            var before = requireNonNull(h.runtime().focusManager().currentFocus());
            assertNotNull(before.partId());
            h.runtime().runEventBatch(dialog::open);
            h.commit();
            h.pressKey(PhysicalKey.ESCAPE, 0, null);
            h.commit();
            assertEquals(before, h.runtime().focusManager().currentFocus());
            assertTrue((radios.partPseudoStateMask(before.partId())
                    & cloud.oruto.core.style.PseudoState.FOCUS_VISIBLE.mask()) != 0);
        }
    }
}
