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
}
